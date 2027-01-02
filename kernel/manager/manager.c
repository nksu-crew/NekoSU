// SPDX-License-Identifier: GPL-3.0-or-later
/* The package database and the build-time APK certificate pin determine the manager. */
#include "klog.h"
#include "guards.h"
#include "manager/manager.h"
#include "manager/abx.h"
#include "ncore/file_ops.h"
#include <crypto/hash.h>
#include <linux/module.h>
#include <linux/fs.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/kernel.h>
#include <linux/sched.h>
#include <linux/cred.h>
#include <linux/rcupdate.h>
#include <linux/uidgid.h>
#include "privilege/profile.h"
#include "lib/symbol/symbol_compat.h"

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

static void mark_authorized_threads(void)
{
	struct task_struct *p, *t;

	rcu_read_lock();
	for_each_process_thread(p, t) {
		if (t->flags & PF_KTHREAD || test_tsk_thread_flag(t, TIF_SYSCALL_TRACEPOINT))
			continue;
		if (nksu_profile_has_uid(__kuid_val(task_uid(t))))
			set_tsk_thread_flag(t, TIF_SYSCALL_TRACEPOINT);
	}
	rcu_read_unlock();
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
		mark_authorized_threads();
		pr_info("verified manager %s UID %u\n", pkg.name, pkg.uid);
	}
	return 0;
}
