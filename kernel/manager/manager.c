// SPDX-License-Identifier: GPL-3.0-or-later
/* The package database and the build-time APK certificate pin determine the manager. */
#include "klog.h"
#include "guards.h"
#include "manager/manager.h"
#include "manager/abx.h"
#include "ncore/file_ops.h"
#include "ncore/daemon.h"
#include <crypto/hash.h>
#include <linux/module.h>
#include <linux/fs.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/kernel.h>
#include <linux/mm.h>
#include <linux/sched.h>
#include <linux/cred.h>
#include <linux/rcupdate.h>
#include <linux/uidgid.h>
#include "privilege/profile.h"
#include "hook/handle.h"
#include "lib/symbol/symbol_compat.h"

static int mark_zygote(void);

static kuid_t manager_kuid = INVALID_UID;

bool is_manager(void)
{
	kuid_t kuid = READ_ONCE(manager_kuid);

	return uid_valid(kuid) && uid_eq(current_uid(), kuid);
}

bool is_manager_uid(uid_t uid)
{
	kuid_t kuid = READ_ONCE(manager_kuid);

	return uid_valid(kuid) && __kuid_val(kuid) == uid;
}

void nksu_manager_revoke(void)
{
	kuid_t old = READ_ONCE(manager_kuid);

	WRITE_ONCE(manager_kuid, INVALID_UID);
	if (uid_valid(old))
		pr_info("revoked manager UID %u\n", __kuid_val(old));
}

struct cert_check {
	struct shash_desc *desc;
	int error;
};

static bool match_cert(const u8 *cert, size_t len, void *ctx)
{
	struct cert_check *check = ctx;
	u8 digest[32];
	char hex[sizeof(digest) * 2 + 1];

	if (check->error || !len)
		return false;
	check->error = crypto_shash_init(check->desc);
	if (!check->error)
		check->error = crypto_shash_update(check->desc, cert, len);
	if (!check->error)
		check->error = crypto_shash_final(check->desc, digest);
	if (check->error)
		return false;

	snprintf(hex, sizeof(hex), "%*phN", (int)sizeof(digest), digest);
	return !strcasecmp(hex, NKSU_MANAGER_CERTHASH);
}

static int find_manager(struct abx_package *pkg)
{
	struct file *file __free(nksu_filp) = NULL;
	void *data __free(nksu_kvfree) = NULL;
	struct crypto_shash *tfm;
	struct cert_check check = {};
	enum abx_result result;
	size_t len;
	int ret;

	if (sizeof(NKSU_MANAGER_CERTHASH) != 65)
		return -ENOKEY;
	file = filp_open(NKSU_PACKAGES_DIR "/" NKSU_PACKAGES_NAME, O_RDONLY | O_NOFOLLOW, 0);
	if (IS_ERR(file))
		return PTR_ERR(file) == -ENOENT ? -ENODATA : PTR_ERR(file);
	if (!S_ISREG(file_inode(file)->i_mode))
		return -EINVAL;
	ret = nksu_kfile_read_all(file, &data, &len);
	if (ret)
		return ret;

	tfm = crypto_alloc_shash("sha256", 0, 0);
	if (IS_ERR(tfm))
		return PTR_ERR(tfm);
	check.desc = kmalloc(sizeof(*check.desc) + crypto_shash_descsize(tfm), GFP_KERNEL);
	if (!check.desc) {
		crypto_free_shash(tfm);
		return -ENOMEM;
	}
	check.desc->tfm = tfm;
	result = abx_find_package_by_cert(data, len, match_cert, &check, pkg);
	kfree(check.desc);
	crypto_free_shash(tfm);
	if (check.error)
		return check.error;
	if (result == ABX_PARSE_ERROR)
		return -EBADMSG;
	if (result == ABX_PACKAGE_NOT_FOUND)
		return -ENODATA;
	/* packages.xml stores the primary user app ID, including sharedUserId. */
	if (!pkg->has_uid || pkg->uid < 10000 || pkg->uid > 19999)
		return -EINVAL;
	return 0;
}

int nksu_manager_refresh(void)
{
	struct abx_package pkg;
	int ret = find_manager(&pkg);

	if (ret) {
		nksu_manager_revoke();
		return ret == -ENODATA ? 0 : ret;
	}
	if (!is_manager_uid(pkg.uid)) {
		WRITE_ONCE(manager_kuid, KUIDT_INIT(pkg.uid));
		ret = mark_zygote();
		if (ret) {
			nksu_manager_revoke();
			return ret;
		}
		pr_info("verified manager %s UID %u\n", pkg.name, pkg.uid);
	}
	return 0;
}

static int get_task_cmdline(struct task_struct *task, char *buffer, int buflen)
{
	unsigned long arg_start, arg_end, len;
	int res = 0;
	struct mm_struct *mm __free(nksu_mmput) = get_task_mm(task);

	if (!mm)
		return 0;

	mmap_read_lock(mm);
	arg_start = mm->arg_start;
	arg_end = mm->arg_end;
	mmap_read_unlock(mm);

	len = arg_end - arg_start;
	if (len > buflen - 1)
		len = buflen - 1;

	if (len > 0) {
		res = access_process_vm(task, arg_start, buffer, len, 0);
		if (res > 0)
			buffer[res] = '\0';
		else
			buffer[0] = '\0';
	}

	return res;
}

/* Cap the thread-group snapshot; the process list is far smaller. */
#define NKSU_ZYGOTE_SNAPSHOT_MAX 4096

static int mark_zygote(void)
{
	struct task_struct *p;
	int n = 0, i;
	char *cmdline_buf __free(nksu_kfree) = kmalloc(256, GFP_KERNEL);

	if (!cmdline_buf)
		return -ENOMEM;

	struct task_struct **tasks __free(nksu_kfree) =
		kmalloc_array(NKSU_ZYGOTE_SNAPSHOT_MAX, sizeof(*tasks), GFP_KERNEL);
	if (!tasks)
		return -ENOMEM;

	/*
	 * get_task_cmdline() sleeps (it takes mmap_lock and calls
	 * access_process_vm()), so it must not run under rcu_read_lock() -- that
	 * warns "Voluntary context switch within RCU read-side critical section".
	 * Pin every candidate under RCU, then read the cmdlines after unlocking.
	 *
	 * The tracepoint flag is only ever set (and new threads inherit it), so a
	 * process already carrying it needs no re-check: skip it here and never
	 * pay for its cmdline copy.  This makes every scan after the first one
	 * touch only newly created processes.
	 */
	rcu_read_lock();
	for_each_process(p) {
		if (p->flags & PF_KTHREAD)
			continue;
		if (test_tsk_thread_flag(p, TIF_SYSCALL_TRACEPOINT))
			continue;
		if (n == NKSU_ZYGOTE_SNAPSHOT_MAX)
			break;
		get_task_struct(p);
		tasks[n++] = p;
	}
	rcu_read_unlock();

	for (i = 0; i < n; i++) {
		pid_t pid;
		uid_t uid;
		const char *label;

		p = tasks[i];
		pid = p->pid;
		rcu_read_lock();
		uid = __kuid_val(task_uid(p));
		rcu_read_unlock();

		/*
		 * Refresh an already-running authorized process: the tracepoint
		 * flag can be cleared by other tracing users between scans, so
		 * its absence does not prove this process is irrelevant.
		 *
		 * App workers may also be pre-forked (USAP on devices where it
		 * is enabled).  Match their short comm first so a failed cmdline
		 * read cannot silently leave the whole app pool unmarked.
		 */
		if (nksu_profile_has_uid(uid)) {
			label = "authorized process";
		} else if (!strncmp(p->comm, "zygote", 6) || !strncmp(p->comm, "usap", 4) ||
			   strstr(p->comm, "app_process")) {
			label = p->comm;
		} else {
			if (get_task_cmdline(p, cmdline_buf, 256) <= 0) {
				pr_warn_ratelimited("cannot read cmdline for pid=%d uid=%u\n", pid,
						    uid);
				goto next;
			}
			if (strncmp(cmdline_buf, "zygote", 6) != 0 &&
			    strncmp(cmdline_buf, "usap", 4) != 0 &&
			    !strstr(cmdline_buf, "app_process"))
				goto next;
			label = cmdline_buf;
		}

		nksu_mark_threads(p);
		pr_info(": marked %s (pid=%d, uid=%u)\n", label, pid, uid);
	next:
		put_task_struct(p);
	}

	return 0;
}
