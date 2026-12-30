// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * profile_store — persist the uid profile table between reboots.
 *
 * The kernel owns the table's lifetime: every successful mutation mirrors
 * the snapshot to a plain-text file under /data, and boot restores it once
 * /data is ready (see ncore/bootstrap.c).  The format is deliberately simple
 * so it is easy to inspect and stays compatible with older files:
 *
 *   # comment
 *   <uid> <caps_hex> <ns> <root_uid> <selinux_domain>
 *
 * <root_uid> is the uid the authorized process switches to after escalation
 * (0 = real root).  Lines written by older builds have no <root_uid> field and
 * are still accepted, defaulting it to 0.
 *
 * File I/O runs under a borrowed cred switched to the nksu domain (which the
 * policy makes unconfined) because the mutating callers — the manager's ioctl
 * handler in particular — run with an app's credentials that cannot touch
 * /data/adb.
 */

#include "klog.h"
#include "guards.h"
#include <linux/capability.h>
#include <linux/cred.h>
#include <linux/errno.h>
#include <linux/fs.h>
#include <linux/kernel.h>
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 8, 0)
#include <linux/minmax.h>
#endif
#include <linux/mm.h>
#include <linux/mutex.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/types.h>

#include "privilege/profile.h"
#include "privilege/profile_store.h"
#include "selinux/selinux.h"

/* Last: redirects filp_open/kernel_read/kernel_write to resolved pointers. */
#include "lib/symbol/symbol_compat.h"

#define NKSU_PROFILE_FILE "/data/adb/nksu/profile.snapshot"
#define NKSU_PROFILE_FILE_MAX (256 * 1024)

static DEFINE_MUTEX(store_lock);
static bool store_suppress;
/* Do not overwrite a snapshot before the boot-time load has run. */
static bool store_loaded;

/* A kernel_cap_t is an 8-byte opaque struct on every supported kernel. */
static inline kernel_cap_t decode_caps(u64 value)
{
	kernel_cap_t caps;

	memset(&caps, 0, sizeof(caps));
	memcpy(&caps, &value, min_t(size_t, sizeof(value), sizeof(caps)));
	return caps;
}

/* ── saving ── */

void nksu_profile_store_save(void)
{
	const struct cred *old;
	struct file *fp __free(nksu_filp) = NULL;
	loff_t pos = 0;
	size_t cap;
	char *buf __free(nksu_kvfree) = NULL;
	int len;

	if (!READ_ONCE(store_loaded) || READ_ONCE(store_suppress))
		return;

	guard(nksu_mutex)(&store_lock);

	cap = 64 + ((size_t)nksu_profile_count() + 1) * 160;
	if (cap > NKSU_PROFILE_FILE_MAX)
		cap = NKSU_PROFILE_FILE_MAX;

	buf = kvmalloc(cap, GFP_KERNEL);
	if (!buf)
		return;

	len = nksu_profile_to_text(buf, cap);
	if (len < 0) {
		/* Should not happen: cap is sized from the entry count. */
		pr_warn("serialize for %s failed: %d\n", NKSU_PROFILE_FILE, len);
		return;
	}

	old = nksu_borrow_creds_begin();
	if (!old)
		return;

	fp = filp_open(NKSU_PROFILE_FILE, O_WRONLY | O_CREAT | O_TRUNC, 0600);
	if (!IS_ERR(fp)) {
		while (pos < len) {
			ssize_t written = nksu_kwrite(fp, buf + pos, (size_t)(len - pos), &pos);

			if (written < 0) {
				pr_err("write %s failed: %d (pos=%lld)\n", NKSU_PROFILE_FILE,
				       (int)written, pos);
				break;
			}
			if (written == 0) {
				pr_err("write %s: short write at %lld\n", NKSU_PROFILE_FILE, pos);
				break;
			}
		}
	} else if (PTR_ERR(fp) != -ENOENT) {
		pr_err("open %s failed: %ld\n", NKSU_PROFILE_FILE, PTR_ERR(fp));
	}

	nksu_borrow_creds_end(old);
}

/* ── parsing ── */

/* Copy `src` (not necessarily NUL-terminated) into `dst`, dropping blanks. */
static void copy_trimmed(char *dst, size_t dst_size, const char *src, size_t src_len)
{
	size_t start = 0, end = src_len;

	while (start < end && (src[start] == ' ' || src[start] == '\t'))
		start++;
	while (end > start && (src[end - 1] == ' ' || src[end - 1] == '\t' || src[end - 1] == '\r'))
		end--;

	if (end - start >= dst_size)
		end = start + dst_size - 1;
	memcpy(dst, src + start, end - start);
	dst[end - start] = '\0';
}

/* Count whitespace-separated tokens, used to tell the old 3/4-field lines
 * (no <root_uid>) apart from the 5-field lines written by current builds. */
static int count_tokens(const char *line)
{
	int n = 0;
	const char *p = line;

	while (*p) {
		while (*p == ' ' || *p == '\t' || *p == '\r')
			p++;
		if (!*p)
			break;
		n++;
		while (*p && *p != ' ' && *p != '\t' && *p != '\r')
			p++;
	}
	return n;
}

static int apply_line(char *line)
{
	char *cursor = line;
	char *token;
	char domain[64];
	unsigned int uid;
	unsigned int root_uid = 0;
	unsigned long long caps;
	int ns;
	int ret;
	bool has_root_uid;

	while (*cursor == ' ' || *cursor == '\t')
		cursor++;
	if (*cursor == '\0' || *cursor == '#' || *cursor == '\r')
		return 0;

	/* 5 tokens means a <root_uid> field is present (current format). */
	has_root_uid = count_tokens(cursor) >= 5;

	token = strsep(&cursor, " \t");
	if (!token)
		return -EINVAL;
	ret = kstrtouint(token, 10, &uid);
	if (ret)
		return ret;

	token = strsep(&cursor, " \t");
	if (!token)
		return -EINVAL;
	ret = kstrtoull(token, 16, &caps);
	if (ret)
		return ret;

	token = strsep(&cursor, " \t");
	if (!token)
		return -EINVAL;
	ret = kstrtoint(token, 10, &ns);
	if (ret)
		return ret;

	if (has_root_uid) {
		token = strsep(&cursor, " \t");
		if (!token)
			return -EINVAL;
		ret = kstrtouint(token, 10, &root_uid);
		if (ret)
			return ret;
	}

	copy_trimmed(domain, sizeof(domain), cursor ? cursor : "", cursor ? strlen(cursor) : 0);
	if (domain[0] == '-' && domain[1] == '\0')
		domain[0] = '\0';

	return nksu_profile_set((uid_t)uid, (uid_t)root_uid, decode_caps(caps), domain, ns);
}

int nksu_profile_store_load(void)
{
	const struct cred *old;
	loff_t pos = 0;
	loff_t size;
	ssize_t rd;
	char *buf __free(nksu_kvfree) = NULL;
	char *cursor;
	int ret = 0;
	struct file *fp __free(nksu_filp) = NULL;

	old = nksu_borrow_creds_begin();
	if (!old)
		return -ENOMEM;

	/*
	 * From here on persistence is allowed: even when the snapshot is absent
	 * or unreadable, future mutations must be written out again.
	 */
	WRITE_ONCE(store_loaded, true);

	fp = filp_open(NKSU_PROFILE_FILE, O_RDONLY, 0);
	if (IS_ERR(fp)) {
		nksu_borrow_creds_end(old);
		return PTR_ERR(fp) == -ENOENT ? 0 : PTR_ERR(fp);
	}

	size = i_size_read(file_inode(fp));
	if (size <= 0 || size > NKSU_PROFILE_FILE_MAX) {
		nksu_borrow_creds_end(old);
		return size > NKSU_PROFILE_FILE_MAX ? -EFBIG : 0;
	}

	buf = kvmalloc((size_t)size + 1, GFP_KERNEL);
	if (!buf) {
		nksu_borrow_creds_end(old);
		return -ENOMEM;
	}

	rd = nksu_kread(fp, buf, (size_t)size, &pos);
	nksu_borrow_creds_end(old);

	if (rd <= 0)
		return rd < 0 ? (int)rd : 0;
	buf[rd] = '\0';

	/*
	 * Suppress persistence while replaying: applying each line goes through
	 * nksu_profile_set(), which would otherwise rewrite the file per entry.
	 */
	WRITE_ONCE(store_suppress, true);

	cursor = buf;
	while (cursor && *cursor) {
		char *line = strsep(&cursor, "\n");

		if (line && *line) {
			int line_ret = apply_line(line);

			if (line_ret && !ret)
				ret = line_ret;
		}
	}

	WRITE_ONCE(store_suppress, false);

	if (ret)
		pr_warn("%s had an entry that failed to load: %d\n", NKSU_PROFILE_FILE, ret);
	return ret;
}
