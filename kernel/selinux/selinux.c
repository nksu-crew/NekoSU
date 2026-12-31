// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * NekoSU SELinux entry point and credential helpers.
 *
 * Android loads the SELinux policy during init's selinux_setup stage, which
 * can happen after the module has probed.  When policy is not ready yet the
 * hook starts a single kthread that waits (bounded) for the initial load and
 * then installs NekoSU's domain and rules.
 */

#include "klog.h"
#include "guards.h"
#include "lib/btf/btf_parser.h"

#include "security.h"
#include "ss/ebitmap.h"
#include "ss/policydb.h"
#include "ss/services.h"
#include "ss/symtab.h"
#include "objsec.h"

#include <linux/btf.h>
#include <linux/capability.h>
#include <linux/cred.h>
#include <linux/delay.h>
#include <linux/err.h>
#include <linux/fs.h>
#include <linux/key.h>
#include <linux/kernel.h>
#include <linux/kthread.h>
#include <linux/magic.h>
#include <linux/mount.h>
#include <linux/mutex.h>
#include <linux/rcupdate.h>
#include <linux/sched.h>
#include <linux/spinlock.h>
#include <linux/string.h>
#include <linux/wait.h>
#include <linux/xattr.h>

#include "selinux/policy.h"
#include "selinux/rule.h"
#include "selinux/selinux.h"

/* Last: redirects unexported symbols through the compat layer. */
#include "lib/symbol/symbol_compat.h"

static struct task_struct *nksu_init_thread;
static DECLARE_WAIT_QUEUE_HEAD(nksu_selinux_wq);

/* ---- enforcing / permissive ---- */

void setenforce(bool status)
{
#ifdef CONFIG_SECURITY_SELINUX_DEVELOP
	WRITE_ONCE(selinux_state.enforcing, status);
#if LINUX_VERSION_CODE < KERNEL_VERSION(6, 4, 0)
	selinux_status_update_setenforce(&selinux_state, status);
#else
	selinux_status_update_setenforce(status);
#endif
#endif
}

bool getenforce(void)
{
#ifdef CONFIG_SECURITY_SELINUX_DEVELOP
	return READ_ONCE(selinux_state.enforcing);
#else
	return true;
#endif
}

/* ---- SELinux LSM blob access ---- */

/*
 * SELinux stores its per-object structs at an LSM blob offset inside
 * cred->security / inode->i_security, not at the start.  The kernel's
 * selinux_cred()/selinux_inode() helpers add selinux_blob_sizes.lbs_*, but
 * referencing that symbol directly creates a relocation against an
 * unexported member and makes the module fail to load.
 *
 * lbs_cred/lbs_inode are values, not structure layouts: the LSM core rewrites
 * them at boot with each module's offset inside the combined blob (and
 * reserves an rcu_head before the first inode blob, so lbs_inode is not 0).
 * BTF only tells us where the field sits inside struct lsm_blob_sizes, so read
 * the value stored there through the resolved symbol.
 */
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 1, 0)
static bool nksu_blob_sizes_resolved;
static u32 nksu_lbs_cred_off;
static u32 nksu_lbs_inode_off;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 13, 0)
static u32 nksu_lbs_superblock_off;
#endif

static int nksu_blob_sizes_resolve(void)
{
	const struct lsm_blob_sizes *blobs = nksu_selinux_blob_sizes;
	struct nksu_btf_field fields[] = {
		{ .name = "lbs_cred", .kind = BTF_KIND_INT, .size = sizeof(int) },
		{ .name = "lbs_inode", .kind = BTF_KIND_INT, .size = sizeof(int) },
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 13, 0)
		{ .name = "lbs_superblock", .kind = BTF_KIND_INT, .size = sizeof(int) },
#endif
	};
	u32 cred_off, inode_off;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 13, 0)
	u32 superblock_off;
#endif
	int ret;

	if (READ_ONCE(nksu_blob_sizes_resolved))
		return 0;

	if (!blobs) {
		pr_err("selinux_blob_sizes is unresolved\n");
		return -ENOENT;
	}

	ret = nksu_btf_resolve_fields("lsm_blob_sizes", fields, ARRAY_SIZE(fields));
	if (ret) {
		/* No BTF: fall back to the layout from the module's headers. */
		pr_warn("cannot look up lsm_blob_sizes in BTF: %d, using header layout\n", ret);
		cred_off = blobs->lbs_cred;
		inode_off = blobs->lbs_inode;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 13, 0)
		superblock_off = blobs->lbs_superblock;
#endif
	} else {
		cred_off = *(const int *)((const char *)blobs + fields[0].offset);
		inode_off = *(const int *)((const char *)blobs + fields[1].offset);
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 13, 0)
		superblock_off = *(const int *)((const char *)blobs + fields[2].offset);
#endif
	}

	/* The core assigns small, naturally aligned offsets. */
	if (cred_off > 4096 || inode_off > 4096 || (cred_off & 3) || (inode_off & 3)) {
		pr_err("implausible LSM blob offsets (cred=%u, inode=%u)\n", cred_off, inode_off);
		return -EINVAL;
	}
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 13, 0)
	if (superblock_off > 4096 || (superblock_off & 3)) {
		pr_err("implausible superblock LSM blob offset %u\n", superblock_off);
		return -EINVAL;
	}
#endif

	nksu_lbs_cred_off = cred_off;
	nksu_lbs_inode_off = inode_off;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 13, 0)
	nksu_lbs_superblock_off = superblock_off;
#endif
	WRITE_ONCE(nksu_blob_sizes_resolved, true);

	if (ret)
		pr_info("SELinux blob offsets: cred=%u inode=%u (header layout)\n", cred_off,
			inode_off);
	else
		pr_info("SELinux blob offsets: cred=%u inode=%u (BTF fields at %u/%u)\n", cred_off,
			inode_off, fields[0].offset, fields[1].offset);
	return 0;
}

struct task_security_struct *nksu_cred_security(const struct cred *cred)
{
	if (unlikely(!READ_ONCE(nksu_blob_sizes_resolved)))
		return ERR_PTR(-EAGAIN);

	return (struct task_security_struct *)((char *)cred->security + nksu_lbs_cred_off);
}

struct inode_security_struct *nksu_inode_security(const struct inode *inode)
{
	if (unlikely(!inode->i_security))
		return ERR_PTR(-EINVAL);
	if (unlikely(!READ_ONCE(nksu_blob_sizes_resolved)))
		return ERR_PTR(-EAGAIN);

	return (struct inode_security_struct *)((char *)inode->i_security + nksu_lbs_inode_off);
}
#else
struct task_security_struct *nksu_cred_security(const struct cred *cred)
{
	return (struct task_security_struct *)cred->security;
}

struct inode_security_struct *nksu_inode_security(const struct inode *inode)
{
	if (unlikely(!inode->i_security))
		return ERR_PTR(-EINVAL);

	return (struct inode_security_struct *)inode->i_security;
}
#endif

struct superblock_security_struct *nksu_selinux_superblock(const struct super_block *sb)
{
	if (unlikely(!sb || !sb->s_security))
		return ERR_PTR(-EINVAL);
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 13, 0)
	if (unlikely(!READ_ONCE(nksu_blob_sizes_resolved)))
		return ERR_PTR(-EAGAIN);
	return (struct superblock_security_struct *)((char *)sb->s_security +
						     nksu_lbs_superblock_off);
#else
	return (struct superblock_security_struct *)sb->s_security;
#endif
}

u32 nksu_current_sid(void)
{
	struct task_security_struct *tsec = nksu_cred_security(current_cred());

	if (IS_ERR(tsec))
		return SECSID_NULL;
	return tsec->sid;
}

/* ---- domain resolution and credential switching ---- */

/*
 * Domain name -> SID cache.  The policy is fixed after boot, so a resolved
 * SID stays valid; a tiny direct-mapped cache avoids reparsing the context on
 * every privileged operation and helper spawn.
 */
#define NKSU_DOMAIN_CACHE 8
#define NKSU_DOMAIN_MAX 64

struct nksu_domain_entry {
	char domain[NKSU_DOMAIN_MAX];
	u32 sid;
};

static struct nksu_domain_entry domain_cache[NKSU_DOMAIN_CACHE];
static unsigned int domain_cache_next;
static DEFINE_MUTEX(domain_cache_lock);

/*
 * The kernel's pre-policy fallback maps every context to SECINITSID_KERNEL
 * and still reports success.  Refuse to resolve (and therefore cache)
 * anything until the initial policy is live.
 */
static bool policy_ready(void)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 6, 0)
	return smp_load_acquire(&selinux_state.initialized);
#elif LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	return READ_ONCE(selinux_state.policy) != NULL;
#else
	return READ_ONCE(selinux_state.initialized);
#endif
}

static int context_to_sid(const char *context, u32 *sid)
{
	int rc;

	if (!policy_ready())
		return -EAGAIN;

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
	rc = security_context_to_sid(context, strlen(context), sid, GFP_KERNEL);
#else
	rc = security_context_to_sid(&selinux_state, context, strlen(context), sid, GFP_KERNEL);
#endif
	if (rc)
		return rc;
	if (*sid == SECSID_NULL)
		return -EINVAL;
	return 0;
}

static int resolve_domain_sid(const char *domain, u32 *sid)
{
	size_t len;
	int i, rc;

	len = strnlen(domain, NKSU_DOMAIN_MAX);
	if (!len || len >= NKSU_DOMAIN_MAX)
		return -ENAMETOOLONG;

	scoped_guard(nksu_mutex, &domain_cache_lock)
	{
		for (i = 0; i < NKSU_DOMAIN_CACHE; i++) {
			if (domain_cache[i].sid && strcmp(domain_cache[i].domain, domain) == 0) {
				*sid = domain_cache[i].sid;
				return 0;
			}
		}
	}

	rc = context_to_sid(domain, sid);
	if (rc)
		return rc;

	scoped_guard(nksu_mutex, &domain_cache_lock)
	{
		i = domain_cache_next;
		domain_cache_next = (domain_cache_next + 1) % NKSU_DOMAIN_CACHE;
		strscpy(domain_cache[i].domain, domain, sizeof(domain_cache[i].domain));
		domain_cache[i].sid = *sid;
	}
	return 0;
}

/*
 * Switch a cred's security context to the given domain.  The old SID is
 * saved in ->osid as selinux_bprm_committing_creds() does.
 */
int set_domain(const char *domain, struct cred *new_cred)
{
	struct task_security_struct *tsec;
	u32 newsid;
	int rc;

	if (!domain || !*domain)
		return -EINVAL;

	rc = resolve_domain_sid(domain, &newsid);
	if (rc) {
		pr_err("failed to get SID for %s: %d\n", domain, rc);
		return rc;
	}

	if (!new_cred->security)
		return -EPERM;

	tsec = nksu_cred_security(new_cred);
	if (IS_ERR(tsec)) {
		pr_err("failed to get cred security structure: %ld\n", PTR_ERR(tsec));
		return PTR_ERR(tsec);
	}

	tsec->osid = tsec->sid;
	tsec->sid = newsid;
	tsec->exec_sid = 0;
	tsec->create_sid = 0;
	tsec->keycreate_sid = 0;
	tsec->sockcreate_sid = 0;
	return 0;
}

/* ---- borrowed credentials ---- */

static struct cred *nksu_domain_cred;
static DEFINE_MUTEX(nksu_domain_cred_lock);

/*
 * 4.9's fscrypt looks the master key up in the credentials' keyrings.  The
 * cached cred may be built in a kernel thread (bootstrap / profile load),
 * where the session keyring is NULL, so file I/O would fail with -ENOKEY even
 * after /data is unlocked.  Android installs the fscrypt keys into init's
 * session keyring, so adopt it.
 */
static void nksu_adopt_init_keyrings(struct cred *cred)
{
#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 7, 0)
	struct task_struct *init;
	struct key *session = NULL;

	rcu_read_lock();
	init = find_task_by_vpid(1);
	if (init)
		session = key_get(__task_cred(init)->session_keyring);
	rcu_read_unlock();

	if (session) {
		key_put(cred->session_keyring);
		cred->session_keyring = session;
	}
#else
	(void)cred;
#endif
}

const struct cred *nksu_borrow_creds_begin(void)
{
	const struct cred *old = NULL;

	mutex_lock(&nksu_domain_cred_lock);

	if (!nksu_domain_cred) {
		struct cred *cred = prepare_creds();

		if (!cred)
			goto out;

		nksu_adopt_init_keyrings(cred);

		cred->cap_effective = CAP_FULL_SET;
		cred->cap_permitted = CAP_FULL_SET;
		cred->cap_bset = CAP_FULL_SET;
		cred->cap_inheritable = CAP_FULL_SET;

		if (set_domain(DOMAIN_CTX, cred)) {
			abort_creds(cred);
			goto out;
		}
		nksu_domain_cred = cred;
	}

	old = override_creds(nksu_domain_cred);

out:
	mutex_unlock(&nksu_domain_cred_lock);
	return old;
}

void nksu_borrow_creds_end(const struct cred *old)
{
	if (old)
		revert_creds(old);
}

void nksu_borrow_creds_release(void)
{
	struct cred *cred;

	mutex_lock(&nksu_domain_cred_lock);
	cred = nksu_domain_cred;
	nksu_domain_cred = NULL;
	mutex_unlock(&nksu_domain_cred_lock);

	if (cred)
		put_cred(cred);
}

/* ---- file relabeling ---- */

static u32 nksu_file_sid;

static void resolve_file_sid(void)
{
	u32 sid;
	int rc;

	if (smp_load_acquire(&nksu_file_sid))
		return;

	rc = context_to_sid(DOMAIN_FILE_CTX, &sid);
	if (rc) {
		pr_err("failed to get SID for %s: %d\n", DOMAIN_FILE_CTX, rc);
		return;
	}
	smp_store_release(&nksu_file_sid, sid);
}

/*
 * Force DOMAIN_FILE onto an already-created path.  The manager bootstrap
 * runs as DOMAIN, which cannot create files directly labeled DOMAIN_FILE
 * (it lacks filesystem associate), so the file is created normally and then
 * relabeled in place: both its cached inode SID and its security.selinux
 * xattr (so the label survives reboot and init can exec the daemon at
 * post-fs-data).
 */
void nksu_relabel_path(const char *path)
{
	struct file *file __free(nksu_filp) = NULL;
	struct inode_security_struct *sec;
	struct inode *inode;
	u32 sid;
	int rc;

	if (!path || !*path)
		return;

	resolve_file_sid();
	sid = smp_load_acquire(&nksu_file_sid);
	if (!sid)
		return;

	file = filp_open(path, O_RDONLY, 0);
	if (IS_ERR(file))
		return;

	inode = file_inode(file);
	if (inode->i_security) {
		sec = nksu_inode_security(inode);
		if (!IS_ERR_OR_NULL(sec)) {
			spin_lock(&sec->lock);
			sec->sid = sid;
			sec->initialized = LABEL_INITIALIZED;
			spin_unlock(&sec->lock);
		}
	}

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 3, 0)
	rc = __vfs_setxattr_noperm(mnt_idmap(file->f_path.mnt), file->f_path.dentry,
				   XATTR_NAME_SELINUX, DOMAIN_FILE_CTX, strlen(DOMAIN_FILE_CTX) + 1,
				   0);
#elif LINUX_VERSION_CODE >= KERNEL_VERSION(5, 12, 0)
	rc = __vfs_setxattr_noperm(mnt_user_ns(file->f_path.mnt), file->f_path.dentry,
				   XATTR_NAME_SELINUX, DOMAIN_FILE_CTX, strlen(DOMAIN_FILE_CTX) + 1,
				   0);
#else
	rc = __vfs_setxattr_noperm(file->f_path.dentry, XATTR_NAME_SELINUX, DOMAIN_FILE_CTX,
				   strlen(DOMAIN_FILE_CTX) + 1, 0);
#endif
	if (rc)
		pr_warn("cannot persist label on %s: %d\n", path, rc);
}

/* ---- policy hook lifecycle ---- */

static int load_hook(void)
{
	int ret;

	if (!getenforce()) {
		pr_info("SELinux was permissive, enabling enforcement\n");
		setenforce(true);
	}

	ret = sepolicy_dup_and_apply();
	if (ret) {
		pr_err("failed to duplicate policy: %d\n", ret);
		return ret;
	}

	ret = sepolicy_init();
	if (ret) {
		pr_err("failed to apply NekoSU sepolicy rules: %d\n", ret);
		sepolicy_restore();
		return ret;
	}

	resolve_file_sid();
	pr_info("SELinux hook active for domain '%s'\n", DOMAIN);
	return 0;
}

/* Poll for the initial policy load, giving up after 30 seconds. */
static int nksu_selinux_init_thread(void *data)
{
	int timeout_ms = 30 * 1000;

	pr_info("waiting for SELinux policy...\n");

	while (timeout_ms > 0 && !policy_ready()) {
		if (kthread_should_stop())
			return 0;
		msleep(10);
		timeout_ms -= 10;
	}

	if (policy_ready()) {
		if (!kthread_should_stop()) {
			int ret = load_hook();

			if (ret)
				pr_err("SELinux hook init failed: %d\n", ret);
		}
	} else {
		pr_err("SELinux policy not ready after 30s, giving up\n");
	}

	/*
	 * Do not return on our own: a running kthread's task_struct is owned
	 * by the module until selinux_exit() calls kthread_stop().
	 */
	wait_event(nksu_selinux_wq, kthread_should_stop());
	return 0;
}

int init_selinux_hook(void)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 1, 0)
	int ret = nksu_blob_sizes_resolve();

	if (ret) {
		pr_err("failed to resolve LSM blob offsets: %d\n", ret);
		return ret;
	}
#endif

	if (!policy_ready()) {
		struct task_struct *thread;

		thread = kthread_run(nksu_selinux_init_thread, NULL, "nksu-selinux-init");
		if (IS_ERR(thread)) {
			pr_err("failed to start SELinux init thread: %ld\n", PTR_ERR(thread));
			return PTR_ERR(thread);
		}
		nksu_init_thread = thread;
		return 0;
	}

	return load_hook();
}

void selinux_exit(void)
{
	if (nksu_init_thread) {
		kthread_stop(nksu_init_thread);
		nksu_init_thread = NULL;
	}

	if (nksu_orig_policy_get()) {
		pr_info("restoring original SELinux policy\n");
		sepolicy_restore();
	}
}
