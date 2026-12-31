// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * SELinux hiding feature.
 *
 * Applications (uid >= 10000) must not see that NekoSU modified the running
 * policy.  Their queries through selinuxfs are answered from the untouched
 * original policy:
 *   - /sys/fs/selinux/context and /sys/fs/selinux/access use the clean policy,
 *   - /sys/fs/selinux/policy returns the serialised clean policy,
 *   - /sys/fs/selinux/status serves a normalized snapshot of the clean boot,
 *   - writes of /proc/self/attr/current (LSM setprocattr) resolve the context
 *     against the clean policy before the normal live permission checks,
 *   - writes of the security.selinux xattr (LSM inode_setxattr) validate the
 *     context against the clean policy after the stock ownership and
 *     RELABELFROM checks.
 *
 * The feature is toggled with IOC_FEATURE_SET and persisted by the manager
 * feature registry.  All hooks are patches to kernel function slots and can
 * be restored when the feature is disabled.
 */

#include "klog.h"
#include "guards.h"

#include <linux/cred.h>
#include <linux/dcache.h>
#include <linux/err.h>
#include <linux/errno.h>
#include <linux/fs.h>
#include <linux/jump_label.h>
#include <linux/kernel.h>
#include <linux/mm.h>
#include <linux/mutex.h>
#include <linux/printk.h>
#include <linux/ptrace.h>
#include <linux/rcupdate.h>
#include <linux/sched.h>
#include <linux/slab.h>
#include <linux/spinlock.h>
#include <linux/string.h>
#include <linux/types.h>
#include <linux/uaccess.h>
#include <linux/version.h>
#include <linux/vmalloc.h>
#include <linux/xattr.h>

#include "security.h"
#include "ss/conditional.h"
#include "ss/context.h"
#include "ss/mls.h"
#include "ss/policydb.h"
#include "ss/services.h"
#include "ss/sidtab.h"
#include "avc.h"
#include "objsec.h"

#include "hook/lsm_hook.h"
#include "hook/patch.h"
#include "manager/feature.h"
#include "selinux/engine.h"
#include "selinux/hide.h"
#include "selinux/policy.h"
#include "selinux/selinux.h"
#include "lib/symbol/symbol.h"

/*
 * symbol_compat.h redirects `selinux_state` to a resolved pointer, and the
 * macro would also rewrite the `struct selinux_state` tag; capture the real
 * type before it is in scope.
 */
#if LINUX_VERSION_CODE < KERNEL_VERSION(6, 4, 0)
typedef struct selinux_state nksu_fake_state_t;
#endif

/* On 4.9/5.x-ss the policy tables and status page live in struct selinux_ss. */
#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 7, 0)
static struct selinux_ss fake_ss;
#endif

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
#define NKSU_STATUS_PAGE (selinux_state.status_page)
#define NKSU_STATUS_LOCK_OBJ (selinux_state.status_lock)
#else
#define NKSU_STATUS_PAGE (selinux_state.ss->status_page)
#define NKSU_STATUS_LOCK_OBJ (selinux_state.ss->status_lock)
#endif

/* Last: redirects unexported symbols through pointers. */
#include "lib/symbol/symbol_compat.h"

/* Android's first application uid. */
#define NKSU_APP_UID_MIN 10000U
#define NKSU_SIMPLE_TRANSACTION_LIMIT (PAGE_SIZE - sizeof(ssize_t))
/* Bound the serialised clean policy (a real policy is a few hundred KiB). */
#define NKSU_POLICY_BLOB_MAX (16U * 1024U * 1024U)
#define NKSU_POLICY_CONFIG_OFFSET 20
#define NKSU_POLICY_BLOB_SLACK (4U * 1024U)

/* Index into selinuxfs's write_op table, mirroring sel_inos in selinuxfs.c. */
enum sel_inos {
	SEL_ROOT_INO = 2,
	SEL_LOAD,
	SEL_ENFORCE,
	SEL_CONTEXT,
	SEL_ACCESS,
	SEL_CREATE,
	SEL_RELABEL,
	SEL_USER,
	SEL_POLICYVERS,
	SEL_COMMIT_BOOLS,
	SEL_MLS,
	SEL_DISABLE,
	SEL_MEMBER,
	SEL_CHECKREQPROT,
	SEL_COMPAT_NET,
	SEL_REJECT_UNKNOWN,
	SEL_DENY_UNKNOWN,
	SEL_STATUS,
	SEL_POLICY,
	SEL_VALIDATE_TRANS,
	SEL_INO_NEXT,
};

typedef ssize_t (*write_op_fn)(struct file *, char *, size_t);

static DEFINE_MUTEX(nksu_hide_mutex);
static bool nksu_hide_running __read_mostly;
static bool nksu_hide_hooked;

static write_op_fn *context_write_slot;
static write_op_fn *access_write_slot;
static write_op_fn orig_context_write;
static write_op_fn orig_access_write;

static int (**status_open_slot)(struct inode *, struct file *);
static int (*orig_status_open)(struct inode *, struct file *);

static ssize_t (**policy_read_slot)(struct file *, char __user *, size_t, loff_t *);
static ssize_t (*orig_policy_read)(struct file *, char __user *, size_t, loff_t *);

static int (**policy_open_slot)(struct inode *, struct file *);
static int (*orig_policy_open)(struct inode *, struct file *);

static ssize_t (**stats_read_slot)(struct file *, char __user *, size_t, loff_t *);
static ssize_t (*orig_stats_read)(struct file *, char __user *, size_t, loff_t *);

typedef int (*nksu_sidtab_hash_stats_fn)(struct sidtab *sidtab, char *page);
static nksu_sidtab_hash_stats_fn nksu_sidtab_hash_stats_p;
NKSU_NOCFI_FN(int, nksu_call_sidtab_hash_stats, (struct sidtab * sidtab, char *page),
	      (nksu_sidtab_hash_stats_p(sidtab, page)))

/* Must match selinuxfs's struct policy_load_memory. */
struct nksu_policy_load_memory {
	size_t len;
	void *data;
};

NKSU_NOCFI_FN(int, nksu_call_status_open, (struct inode * inode, struct file *filp),
	      (orig_status_open(inode, filp)))
NKSU_NOCFI_FN(ssize_t, nksu_call_context_write, (struct file * file, char *buf, size_t size),
	      (orig_context_write(file, buf, size)))
NKSU_NOCFI_FN(ssize_t, nksu_call_access_write, (struct file * file, char *buf, size_t size),
	      (orig_access_write(file, buf, size)))
NKSU_NOCFI_FN(ssize_t, nksu_call_policy_read,
	      (struct file * file, char __user *buf, size_t count, loff_t *ppos),
	      (orig_policy_read(file, buf, count, ppos)))
NKSU_NOCFI_FN(int, nksu_call_policy_open, (struct inode * inode, struct file *filp),
	      (orig_policy_open(inode, filp)))
NKSU_NOCFI_FN(ssize_t, nksu_call_stats_read,
	      (struct file * file, char __user *buf, size_t count, loff_t *ppos),
	      (orig_stats_read(file, buf, count, ppos)))

static struct page *fake_status;

/* Serialised clean policy, captured once when the feature is first enabled. */
static void *clean_policy_data;
static size_t clean_policy_len;
static DEFINE_MUTEX(clean_policy_lock);

/* core.c: false for a first-stage (vendor_boot) load, true for a late insmod. */
extern bool late_load;

/* ---- clean status snapshot ---- */

static void nksu_fake_status_prepare(void)
{
	struct selinux_kernel_status *cur, *copy;
	struct page *page;

	mutex_lock(&NKSU_STATUS_LOCK_OBJ);
	if (fake_status)
		goto out;
	if (!NKSU_STATUS_PAGE) {
		pr_warn("SELinux status page not ready\n");
		goto out;
	}

	cur = page_address(NKSU_STATUS_PAGE);
	if (!cur->enforcing && !late_load) {
		pr_warn("SELinux is permissive at early load, fake status skipped\n");
		goto out;
	}

	page = alloc_page(GFP_KERNEL | __GFP_ZERO);
	if (!page)
		goto out;

	copy = page_address(page);
	memcpy(copy, cur, sizeof(*copy));

	/*
	 * The live page may already include NekoSU's own policy publications,
	 * so normalize to what a stock boot ends with: creation sentinel below
	 * 6.10, one policy load plus one setenforce above.
	 */
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 10, 0)
	copy->sequence = 4;
	copy->policyload = 1;
#else
	copy->sequence = 0;
	copy->policyload = 0;
#endif
	if (!copy->enforcing)
		copy->enforcing = 1;

	fake_status = page;
	pr_info("fake status ready: sequence=%u policyload=%u enforcing=%u\n", copy->sequence,
		copy->policyload, copy->enforcing);
out:
	mutex_unlock(&NKSU_STATUS_LOCK_OBJ);
}

static int nksu_status_open(struct inode *inode, struct file *filp)
{
	void *page;
	int ret;

	if (likely(current_uid().val < NKSU_APP_UID_MIN || !READ_ONCE(nksu_hide_running)))
		return nksu_call_status_open(inode, filp);

	mutex_lock(&NKSU_STATUS_LOCK_OBJ);
	page = fake_status;
	mutex_unlock(&NKSU_STATUS_LOCK_OBJ);
	if (page) {
		filp->private_data = page;
		return 0;
	}

	/*
	 * The stock handler allocates the status page lazily on first open.
	 * Run it first so the page exists, then build our snapshot and serve
	 * that snapshot to this opener too.
	 */
	ret = nksu_call_status_open(inode, filp);
	if (!ret) {
		nksu_fake_status_prepare();
		mutex_lock(&NKSU_STATUS_LOCK_OBJ);
		if (fake_status)
			filp->private_data = fake_status;
		mutex_unlock(&NKSU_STATUS_LOCK_OBJ);
	}
	return ret;
}

/* ---- hidden policy open / sidtab stats ---- */

/*
 * selinuxfs read/mmap/release all use the copy prepared by open(); replace it
 * for hidden apps so read() and mmap() expose the clean policy.
 */
static struct nksu_policy_load_memory *nksu_clean_policy_dup_for_file(void)
{
	struct nksu_policy_load_memory *plm;
	void *copy = NULL;
	void *data;
	size_t len;

	guard(nksu_mutex)(&clean_policy_lock);
	data = smp_load_acquire(&clean_policy_data);
	len = READ_ONCE(clean_policy_len);
	if (!data || !len)
		return ERR_PTR(-EAGAIN);
	copy = vmalloc(len);
	if (!copy)
		return ERR_PTR(-ENOMEM);
	memcpy(copy, data, len);
	plm = kzalloc(sizeof(*plm), GFP_KERNEL);
	if (!plm) {
		vfree(copy);
		return ERR_PTR(-ENOMEM);
	}
	plm->len = len;
	plm->data = copy;
	return plm;
}

static int nksu_open_policy(struct inode *inode, struct file *filp)
{
	struct nksu_policy_load_memory *plm, *old;
	int ret;

	if (likely(current_uid().val < NKSU_APP_UID_MIN || !READ_ONCE(nksu_hide_running)))
		return nksu_call_policy_open(inode, filp);

	plm = nksu_clean_policy_dup_for_file();
	if (IS_ERR(plm))
		return PTR_ERR(plm);

	ret = nksu_call_policy_open(inode, filp);
	if (ret) {
		vfree(plm->data);
		kfree(plm);
		return ret;
	}

	old = filp->private_data;
	filp->private_data = plm;
	if (old) {
		vfree(old->data);
		kfree(old);
	}

	if ((size_t)i_size_read(inode) != plm->len) {
		inode_lock(inode);
		i_size_write(inode, plm->len);
		inode_unlock(inode);
	}
	return 0;
}

static ssize_t nksu_stats_read(struct file *filp, char __user *buf, size_t count, loff_t *ppos)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	struct selinux_policy *orig;
	char *page;
	ssize_t length;
#endif

	if (likely(current_uid().val < NKSU_APP_UID_MIN || !READ_ONCE(nksu_hide_running)))
		return nksu_call_stats_read(filp, buf, count, ppos);

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	orig = nksu_orig_policy_get();
	if (!orig || !nksu_sidtab_hash_stats_p)
		return nksu_call_stats_read(filp, buf, count, ppos);

	page = (char *)__get_free_page(GFP_KERNEL);
	if (!page)
		return -ENOMEM;
	length = nksu_call_sidtab_hash_stats(orig->sidtab, page);
	if (length >= 0)
		length = simple_read_from_buffer(buf, count, ppos, page, length);
	free_page((unsigned long)page);
	return length;
#else
	return nksu_call_stats_read(filp, buf, count, ppos);
#endif
}

/* ---- clean policy queries ---- */

#if LINUX_VERSION_CODE < KERNEL_VERSION(6, 4, 0)
static nksu_fake_state_t fake_state;
#endif

static int nksu_clean_context_to_sid(const char *scontext, u32 scontext_len, u32 *sid)
{
	if (!nksu_orig_policy_get())
		return -EAGAIN;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
	return nksu_engine_context_to_sid(nksu_orig_policy_get(), scontext, scontext_len, sid,
					  SECSID_NULL, GFP_KERNEL);
#else
	return security_context_to_sid(&fake_state, scontext, scontext_len, sid, GFP_KERNEL);
#endif
}

static int nksu_clean_sid_to_context(u32 sid, char **scontext, u32 *scontext_len)
{
	if (!nksu_orig_policy_get())
		return -EAGAIN;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
	return nksu_engine_sid_to_context(nksu_orig_policy_get(), sid, scontext, scontext_len);
#else
	return security_sid_to_context(&fake_state, sid, scontext, scontext_len);
#endif
}

static void nksu_clean_compute_av(u32 ssid, u32 tsid, u16 tclass, struct av_decision *avd)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
	if (nksu_orig_policy_get()) {
		nksu_engine_compute_av(nksu_orig_policy_get(), ssid, tsid, tclass, avd);
		return;
	}
	memset(avd, 0, sizeof(*avd));
	avd->auditdeny = 0xffffffff;
#else
	security_compute_av_user(&fake_state, ssid, tsid, tclass, avd);
#endif
}

/* ---- selinuxfs write handlers ---- */

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
#define NKSU_AVC_HAS_PERM(...) avc_has_perm(__VA_ARGS__)
#define NKSU_BOUNDED_TRANSITION(old, new) security_bounded_transition(old, new)
#else
#define NKSU_AVC_HAS_PERM(...) avc_has_perm(&selinux_state, __VA_ARGS__)
#define NKSU_BOUNDED_TRANSITION(old, new) security_bounded_transition(&selinux_state, old, new)
#endif

static ssize_t nksu_write_context(struct file *file, char *buf, size_t size)
{
	char *canon = NULL;
	u32 sid, len;
	ssize_t length;

	if (likely(current_uid().val < NKSU_APP_UID_MIN || !READ_ONCE(nksu_hide_running)))
		return nksu_call_context_write(file, buf, size);

	length = NKSU_AVC_HAS_PERM(nksu_current_sid(), SECINITSID_SECURITY, SECCLASS_SECURITY,
				   SECURITY__CHECK_CONTEXT, NULL);
	if (length)
		return length;

	length = nksu_clean_context_to_sid(buf, size, &sid);
	if (length)
		return length;

	length = nksu_clean_sid_to_context(sid, &canon, &len);
	if (length)
		goto out;

	length = -ERANGE;
	if (len > NKSU_SIMPLE_TRANSACTION_LIMIT)
		goto out;

	memcpy(buf, canon, len);
	length = len;
out:
	kfree(canon);
	return length;
}

static ssize_t nksu_write_access(struct file *file, char *buf, size_t size)
{
	char *scon = NULL, *tcon = NULL;
	u32 ssid, tsid;
	u16 tclass;
	struct av_decision avd;
	ssize_t length;

	if (likely(current_uid().val < NKSU_APP_UID_MIN || !READ_ONCE(nksu_hide_running)))
		return nksu_call_access_write(file, buf, size);

	length = NKSU_AVC_HAS_PERM(nksu_current_sid(), SECINITSID_SECURITY, SECCLASS_SECURITY,
				   SECURITY__COMPUTE_AV, NULL);
	if (length)
		return length;

	length = -ENOMEM;
	scon = kzalloc(2 * (size + 1), GFP_KERNEL);
	if (!scon)
		return length;
	tcon = scon + size + 1;

	length = -EINVAL;
	if (sscanf(buf, "%s %s %hu", scon, tcon, &tclass) != 3)
		goto out;

	length = nksu_clean_context_to_sid(scon, strlen(scon), &ssid);
	if (length)
		goto out;
	length = nksu_clean_context_to_sid(tcon, strlen(tcon), &tsid);
	if (length)
		goto out;

	nksu_clean_compute_av(ssid, tsid, tclass, &avd);

	/*
	 * Stock reads 1 here (the policy's real load counter); the hidden
	 * status snapshot is normalized to the same generation.
	 */
	avd.seqno = 1;
	length = scnprintf(buf, NKSU_SIMPLE_TRANSACTION_LIMIT, "%x %x %x %x %u %x", avd.allowed,
			   0xffffffff, avd.auditallow, avd.auditdeny, avd.seqno, avd.flags);
out:
	kfree(scon);
	return length;
}

/* ---- selinuxfs policy read handler ---- */

static ssize_t nksu_read_policy(struct file *file, char __user *buf, size_t count, loff_t *ppos)
{
	void *data;
	size_t len;
	ssize_t ret;

	if (likely(current_uid().val < NKSU_APP_UID_MIN || !READ_ONCE(nksu_hide_running)))
		return nksu_call_policy_read(file, buf, count, ppos);

	ret = NKSU_AVC_HAS_PERM(nksu_current_sid(), SECINITSID_SECURITY, SECCLASS_SECURITY,
				SECURITY__READ_POLICY, NULL);
	if (ret)
		return ret;

	guard(nksu_mutex)(&clean_policy_lock);
	data = smp_load_acquire(&clean_policy_data);
	len = READ_ONCE(clean_policy_len);
	if (!data)
		return -EAGAIN;
	return simple_read_from_buffer(buf, count, ppos, data, len);
}

/* ---- serialised clean policy ---- */

static int nksu_clean_policy_prepare(void)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	struct selinux_policy *pol = nksu_orig_policy_get();
	struct policydb *pdb;
#else
	struct policydb *pol = nksu_orig_policy_get();
	struct policydb *pdb = pol;
#endif
	struct policy_file fp;
	void *data;
	size_t alloc, len;
	int ret;

	if (smp_load_acquire(&clean_policy_data))
		return 0;
	if (!pol)
		return -EAGAIN;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	pdb = &pol->policydb;
#endif

	alloc = pdb->len + (size_t)pdb->p_types.nprim * (sizeof(u32) + sizeof(u64)) +
		NKSU_POLICY_BLOB_SLACK;
	if (!alloc || alloc > NKSU_POLICY_BLOB_MAX)
		return -EINVAL;

	data = vmalloc(alloc);
	if (!data)
		return -ENOMEM;

	fp.data = data;
	fp.len = alloc;
	ret = policydb_write(pdb, &fp);
	if (ret) {
		vfree(data);
		return ret;
	}
	if (fp.len > alloc) {
		vfree(data);
		return -EOVERFLOW;
	}
	len = alloc - fp.len;

#if LINUX_VERSION_CODE < KERNEL_VERSION(6, 18, 0)
	if (len >= NKSU_POLICY_CONFIG_OFFSET + sizeof(u32)) {
		u32 *config = (u32 *)((unsigned long)data + NKSU_POLICY_CONFIG_OFFSET);

		if (pdb->android_netlink_route)
			*config |= POLICYDB_CONFIG_ANDROID_NETLINK_ROUTE;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 0, 0)
		if (pdb->android_netlink_getneigh)
			*config |= POLICYDB_CONFIG_ANDROID_NETLINK_GETNEIGH;
#endif
	}
#endif

	guard(nksu_mutex)(&clean_policy_lock);
	WRITE_ONCE(clean_policy_len, len);
	smp_store_release(&clean_policy_data, data);
	pr_info("captured %zu-byte clean policy\n", len);
	return 0;
}

static void nksu_clean_policy_release(void)
{
	void *data;

	mutex_lock(&clean_policy_lock);
	data = smp_load_acquire(&clean_policy_data);
	if (!data) {
		mutex_unlock(&clean_policy_lock);
		return;
	}
	smp_store_release(&clean_policy_data, NULL);
	WRITE_ONCE(clean_policy_len, 0);
	mutex_unlock(&clean_policy_lock);
	vfree(data);
}

/* ---- setprocattr LSM hook ---- */

#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 9, 0)
typedef int (*nksu_setprocattr_fn)(struct task_struct *p, char *name, void *value, size_t size);
#define NKSU_SETPROC_PARAMS struct task_struct *p, char *name, void *value, size_t size
#define NKSU_SETPROC_ARGS p, name, value, size
#else
typedef int (*nksu_setprocattr_fn)(const char *name, void *value, size_t size);
#define NKSU_SETPROC_PARAMS const char *name, void *value, size_t size
#define NKSU_SETPROC_ARGS name, value, size
#endif

static u32 nksu_cred_sid(const struct cred *cred)
{
	struct task_security_struct *tsec = nksu_cred_security(cred);

	if (IS_ERR(tsec))
		return SECSID_NULL;
	return tsec->sid;
}

static u32 nksu_task_sid_obj(const struct task_struct *task)
{
	u32 sid;

	rcu_read_lock();
	sid = nksu_cred_sid(__task_cred(task));
	rcu_read_unlock();
	return sid;
}

static u32 nksu_ptrace_parent_sid(void)
{
	u32 sid = 0;
	struct task_struct *tracer;

	rcu_read_lock();
	tracer = ptrace_parent(current);
	if (tracer)
		sid = nksu_task_sid_obj(tracer);
	rcu_read_unlock();
	return sid;
}

static int nksu_setprocattr(NKSU_SETPROC_PARAMS);

static struct nksu_lsm_hook nksu_setprocattr_hook =
	NKSU_LSM_HOOK_INIT(setprocattr, "selinux_setprocattr", nksu_setprocattr);

NKSU_NOCFI_FN(int, nksu_call_setprocattr_orig, (NKSU_SETPROC_PARAMS),
	      (((nksu_setprocattr_fn)nksu_setprocattr_hook.original)(NKSU_SETPROC_ARGS)))

static int nksu_setprocattr(NKSU_SETPROC_PARAMS)
{
	struct task_security_struct *tsec;
	struct cred *new;
	u32 mysid, clean_sid = 0, sid = 0, ptsid;
	int error;
	char *str = value;

#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 9, 0)
	if (p != current)
		goto call_orig;
#endif

	if (likely(current_uid().val < NKSU_APP_UID_MIN || !READ_ONCE(nksu_hide_running)))
		goto call_orig;
	if (strcmp(name, "current")) {
		/* Make hidden types fail like unknown types before the live check. */
		if (size && str[0] && str[0] != '\n') {
			if (str[size - 1] == '\n') {
				str[size - 1] = 0;
				size--;
			}
			error = nksu_clean_context_to_sid(value, size, &clean_sid);
			if (error)
				return error;
		}
		goto call_orig;
	}

	mysid = nksu_current_sid();
	error = NKSU_AVC_HAS_PERM(mysid, mysid, SECCLASS_PROCESS, PROCESS__SETCURRENT, NULL);
	if (error)
		return error;

	/* Obtain the SID for the requested context, if one was specified. */
	if (size && str[0] && str[0] != '\n') {
		if (str[size - 1] == '\n') {
			str[size - 1] = 0;
			size--;
		}
		/*
		 * Validate against the clean policy so an app cannot observe
		 * NekoSU-only types, then resolve again in the live policy for
		 * the actual permission checks and assignment.
		 */
		error = nksu_clean_context_to_sid(value, size, &clean_sid);
		if (error)
			return error;
		error = nksu_live_context_to_sid(value, size, &sid);
		if (error)
			return error;
	}

	new = prepare_creds();
	if (!new)
		return -ENOMEM;

	tsec = nksu_cred_security(new);
	if (IS_ERR(tsec)) {
		error = PTR_ERR(tsec);
		goto abort_change;
	}
	error = -EINVAL;
	if (sid == 0)
		goto abort_change;

	if (!current_is_single_threaded()) {
		/* Multi-threaded (or undetectable): enforce bounded transition. */
		if (!nksu_security_bounded_transition) {
			error = -ENOSYS;
			goto abort_change;
		}
		error = NKSU_BOUNDED_TRANSITION(tsec->sid, sid);
		if (error)
			goto abort_change;
	}

	error = NKSU_AVC_HAS_PERM(tsec->sid, sid, SECCLASS_PROCESS, PROCESS__DYNTRANSITION, NULL);
	if (error)
		goto abort_change;

	ptsid = nksu_ptrace_parent_sid();
	if (ptsid != 0) {
		error = NKSU_AVC_HAS_PERM(ptsid, sid, SECCLASS_PROCESS, PROCESS__PTRACE, NULL);
		if (error)
			goto abort_change;
	}

	tsec->sid = sid;
	commit_creds(new);
	return size;

abort_change:
	abort_creds(new);
	return error;

call_orig:
	return nksu_call_setprocattr_orig(NKSU_SETPROC_ARGS);
}

/* ---- inode_setxattr LSM hook ---- */

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 3, 0)
typedef int (*nksu_inode_setxattr_fn)(struct mnt_idmap *idmap, struct dentry *dentry,
				      const char *name, const void *value, size_t size,
				      int flags);
#define NKSU_SETXATTR_PARAMS                                                              \
	struct mnt_idmap *idmap, struct dentry *dentry, const char *name,                 \
		const void *value, size_t size, int flags
#define NKSU_SETXATTR_ARGS idmap, dentry, name, value, size, flags
#elif LINUX_VERSION_CODE >= KERNEL_VERSION(5, 12, 0)
typedef int (*nksu_inode_setxattr_fn)(struct user_namespace *mnt_userns, struct dentry *dentry,
				      const char *name, const void *value, size_t size,
				      int flags);
#define NKSU_SETXATTR_PARAMS                                                              \
	struct user_namespace *mnt_userns, struct dentry *dentry, const char *name,       \
		const void *value, size_t size, int flags
#define NKSU_SETXATTR_ARGS mnt_userns, dentry, name, value, size, flags
#else
typedef int (*nksu_inode_setxattr_fn)(struct dentry *dentry, const char *name,
				      const void *value, size_t size, int flags);
#define NKSU_SETXATTR_PARAMS                                                              \
	struct dentry *dentry, const char *name, const void *value, size_t size, int flags
#define NKSU_SETXATTR_ARGS dentry, name, value, size, flags
#endif

static int nksu_inode_setxattr(NKSU_SETXATTR_PARAMS);

static struct nksu_lsm_hook nksu_inode_setxattr_hook =
	NKSU_LSM_HOOK_INIT(inode_setxattr, "selinux_inode_setxattr", nksu_inode_setxattr);

NKSU_NOCFI_FN(int, nksu_call_inode_setxattr_orig, (NKSU_SETXATTR_PARAMS),
	      (((nksu_inode_setxattr_fn)nksu_inode_setxattr_hook.original)(NKSU_SETXATTR_ARGS)))

static int nksu_inode_setxattr(NKSU_SETXATTR_PARAMS)
{
	struct inode_security_struct *isec;
	struct superblock_security_struct *sbsec;
	struct common_audit_data ad;
	struct inode *inode;
	u32 clean_sid = 0;
	int error;

	if (likely(current_uid().val < NKSU_APP_UID_MIN || !READ_ONCE(nksu_hide_running)))
		goto call_orig;
	if (strcmp(name, XATTR_NAME_SELINUX))
		goto call_orig;
	if (!value || !size)
		goto call_orig;

	inode = d_backing_inode(dentry);
	if (!inode)
		goto call_orig;

	sbsec = nksu_selinux_superblock(inode->i_sb);
	if (IS_ERR(sbsec))
		goto call_orig;
	if (!(sbsec->flags & SBLABEL_MNT))
		return -EOPNOTSUPP;

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 3, 0)
	if (!inode_owner_or_capable(idmap, inode))
#elif LINUX_VERSION_CODE >= KERNEL_VERSION(5, 12, 0)
	if (!inode_owner_or_capable(mnt_userns, inode))
#else
	if (!inode_owner_or_capable(inode))
#endif
		return -EPERM;

	isec = nksu_inode_security(inode);
	if (IS_ERR_OR_NULL(isec))
		goto call_orig;
	if (READ_ONCE(isec->initialized) != LABEL_INITIALIZED)
		goto call_orig;

	ad.type = LSM_AUDIT_DATA_DENTRY;
	ad.u.dentry = dentry;
	error = NKSU_AVC_HAS_PERM(nksu_current_sid(), isec->sid, isec->sclass,
				  FILE__RELABELFROM, &ad);
	if (error)
		return error;

	/*
	 * Stock converts the context only after the checks above; replacing the
	 * conversion with the clean policy makes hidden types fail like unknown
	 * types without changing any earlier error.
	 */
	error = nksu_clean_context_to_sid(value, size, &clean_sid);
	if (error)
		return error;

call_orig:
	return nksu_call_inode_setxattr_orig(NKSU_SETXATTR_ARGS);
}

/* ---- hook installation and teardown ---- */

static int nksu_hide_unhook(void)
{
	int ret = 0, err;

	if (context_write_slot) {
		err = nksu_patch_text(context_write_slot, &orig_context_write,
				      sizeof(orig_context_write));
		if (err) {
			pr_err("restore context write: %d\n", err);
			ret = err;
		} else {
			context_write_slot = NULL;
			orig_context_write = NULL;
		}
	}
	if (access_write_slot) {
		err = nksu_patch_text(access_write_slot, &orig_access_write,
				      sizeof(orig_access_write));
		if (err) {
			pr_err("restore access write: %d\n", err);
			ret = ret ? ret : err;
		} else {
			access_write_slot = NULL;
			orig_access_write = NULL;
		}
	}
	if (policy_read_slot && orig_policy_read) {
		err = nksu_patch_text(policy_read_slot, &orig_policy_read,
				      sizeof(orig_policy_read));
		if (err) {
			pr_err("restore policy read: %d\n", err);
			ret = ret ? ret : err;
		} else {
			policy_read_slot = NULL;
			orig_policy_read = NULL;
		}
	}
	if (policy_open_slot && orig_policy_open) {
		err = nksu_patch_text(policy_open_slot, &orig_policy_open,
				      sizeof(orig_policy_open));
		if (err) {
			pr_err("restore policy open: %d\n", err);
			ret = ret ? ret : err;
		} else {
			policy_open_slot = NULL;
			orig_policy_open = NULL;
		}
	}
	if (stats_read_slot && orig_stats_read) {
		err = nksu_patch_text(stats_read_slot, &orig_stats_read,
				      sizeof(orig_stats_read));
		if (err) {
			pr_err("restore sidtab stats read: %d\n", err);
			ret = ret ? ret : err;
		} else {
			stats_read_slot = NULL;
			orig_stats_read = NULL;
		}
	}
	if (status_open_slot && orig_status_open) {
		err = nksu_patch_text(status_open_slot, &orig_status_open,
				      sizeof(orig_status_open));
		if (err) {
			pr_err("restore status open: %d\n", err);
			ret = ret ? ret : err;
		} else {
			status_open_slot = NULL;
			orig_status_open = NULL;
		}
	}

	nksu_lsm_unhook(&nksu_inode_setxattr_hook);
	if (nksu_inode_setxattr_hook.entry) {
		pr_err("restore inode_setxattr hook failed\n");
		ret = ret ? ret : -EIO;
	}
	nksu_lsm_unhook(&nksu_setprocattr_hook);
	if (nksu_setprocattr_hook.entry) {
		pr_err("restore setprocattr hook failed\n");
		ret = ret ? ret : -EIO;
	}

	return ret;
}

static int nksu_hide_enable(void)
{
	struct file_operations *policy_ops, *status_ops;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	struct file_operations *stats_ops;
#endif
	write_op_fn *write_op, new_write;
	int ret;

	if (!nksu_orig_policy_get()) {
		pr_err("no original SELinux policy available\n");
		return -EAGAIN;
	}

	write_op = (write_op_fn *)NKSU_KSYM_LOOKUP("write_op");
	if (!write_op) {
		pr_err("symbol 'write_op' not found\n");
		return -ENOSYS;
	}
	status_ops = (struct file_operations *)NKSU_KSYM_TRY_LOOKUP("sel_handle_status_ops");
	if (!status_ops) {
		pr_err("symbol 'sel_handle_status_ops' not found\n");
		return -ENOSYS;
	}
	policy_ops = (struct file_operations *)NKSU_KSYM_TRY_LOOKUP("sel_policy_ops");
	if (!policy_ops) {
		pr_err("symbol 'sel_policy_ops' not found\n");
		return -ENOSYS;
	}
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	stats_ops = (struct file_operations *)NKSU_KSYM_TRY_LOOKUP("sel_sidtab_hash_stats_ops");
	nksu_sidtab_hash_stats_p =
		(nksu_sidtab_hash_stats_fn)NKSU_KSYM_TRY_LOOKUP("sidtab_hash_stats");
#endif

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
	nksu_engine_init();
#elif LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	fake_state.initialized = true;
	fake_state.policy = nksu_orig_policy_get();
#else
	memset(&fake_ss, 0, sizeof(fake_ss));
	fake_ss.policydb = *nksu_orig_policy_get();
	fake_ss.sidtab = selinux_state.ss->sidtab;
	fake_ss.map = selinux_state.ss->map;
	fake_ss.latest_granting = selinux_state.ss->latest_granting;
	rwlock_init(&fake_ss.policy_rwlock);
	mutex_init(&fake_ss.status_lock);
	fake_state.initialized = true;
	fake_state.ss = &fake_ss;
#endif

	if (!nksu_security_bounded_transition)
		pr_warn("security_bounded_transition not found\n");

	if (!nksu_current_is_single_threaded)
		pr_warn("current_is_single_threaded not found\n");

	ret = nksu_clean_policy_prepare();
	if (ret) {
		pr_err("cannot prepare clean policy: %d\n", ret);
		return ret;
	}

	context_write_slot = &write_op[SEL_CONTEXT];
	orig_context_write = *context_write_slot;
	new_write = nksu_write_context;
	ret = nksu_patch_text(context_write_slot, &new_write, sizeof(new_write));
	if (ret) {
		pr_err("patch context write: %d\n", ret);
		context_write_slot = NULL;
		orig_context_write = NULL;
		goto rollback;
	}

	access_write_slot = &write_op[SEL_ACCESS];
	orig_access_write = *access_write_slot;
	new_write = nksu_write_access;
	ret = nksu_patch_text(access_write_slot, &new_write, sizeof(new_write));
	if (ret) {
		pr_err("patch access write: %d\n", ret);
		access_write_slot = NULL;
		orig_access_write = NULL;
		goto rollback;
	}

	policy_read_slot = &policy_ops->read;
	orig_policy_read = *policy_read_slot;
	{
		ssize_t (*new_read)(struct file *, char __user *, size_t, loff_t *) =
			nksu_read_policy;

		ret = nksu_patch_text(policy_read_slot, &new_read, sizeof(new_read));
	}
	if (ret) {
		pr_err("patch policy read: %d\n", ret);
		policy_read_slot = NULL;
		orig_policy_read = NULL;
		goto rollback;
	}

	policy_open_slot = &policy_ops->open;
	orig_policy_open = *policy_open_slot;
	{
		int (*new_open)(struct inode *, struct file *) = nksu_open_policy;

		ret = nksu_patch_text(policy_open_slot, &new_open, sizeof(new_open));
	}
	if (ret) {
		pr_err("patch policy open: %d\n", ret);
		policy_open_slot = NULL;
		orig_policy_open = NULL;
		goto rollback;
	}

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	if (stats_ops && nksu_sidtab_hash_stats_p) {
		stats_read_slot = &stats_ops->read;
		orig_stats_read = *stats_read_slot;
		{
			ssize_t (*new_read)(struct file *, char __user *, size_t,
					    loff_t *) = nksu_stats_read;

			ret = nksu_patch_text(stats_read_slot, &new_read, sizeof(new_read));
		}
		if (ret) {
			pr_err("patch sidtab stats read: %d\n", ret);
			stats_read_slot = NULL;
			orig_stats_read = NULL;
			goto rollback;
		}
	}
#endif

	status_open_slot = &status_ops->open;
	orig_status_open = *status_open_slot;
	{
		int (*new_open)(struct inode *, struct file *) = nksu_status_open;

		ret = nksu_patch_text(status_open_slot, &new_open, sizeof(new_open));
	}
	if (ret) {
		pr_err("patch status open: %d\n", ret);
		status_open_slot = NULL;
		orig_status_open = NULL;
		goto rollback;
	}

	/*
	 * The LSM hooks are best-effort: context/access/policy/status hiding
	 * above is the core of the feature.
	 */
	ret = nksu_lsm_hook(&nksu_setprocattr_hook);
	if (ret)
		pr_warn("setprocattr hook not installed: %d\n", ret);
	ret = nksu_lsm_hook(&nksu_inode_setxattr_hook);
	if (ret)
		pr_warn("inode_setxattr hook not installed: %d\n", ret);

	nksu_fake_status_prepare();
	pr_info("SELinux hiding enabled\n");
	return 0;

rollback:
	if (nksu_hide_unhook())
		pr_err("rollback incomplete\n");
	return ret;
}

static int nksu_hide_disable(void)
{
	int ret;

	if (!nksu_hide_running && !nksu_hide_hooked)
		return 0;

	ret = nksu_hide_unhook();
	if (ret) {
		pr_err("disable failed, hooks still installed: %d\n", ret);
		return ret;
	}
	nksu_hide_hooked = false;
	if (nksu_hide_running) {
		nksu_hide_running = false;
		pr_info("SELinux hiding disabled\n");
	}
	return 0;
}

/* ---- feature registry glue ---- */

static int nksu_hide_feature_get(u32 *value)
{
	*value = READ_ONCE(nksu_hide_running) ? 1 : 0;
	return 0;
}

static int nksu_hide_apply(u32 value)
{
	int ret = 0;

	mutex_lock(&nksu_hide_mutex);
	if (value) {
		if (!nksu_hide_running) {
			if (nksu_hide_hooked) {
				ret = nksu_hide_disable();
				if (ret)
					goto out;
			}
			ret = nksu_hide_enable();
			if (!ret) {
				nksu_hide_hooked = true;
				nksu_hide_running = true;
			} else {
				/* Keep tracking partial hook installs so retry can unhook them. */
				nksu_hide_hooked = true;
				if (!nksu_hide_disable())
					pr_warn("rolled back partial SELinux hide hooks\n");
			}
		}
	} else if (nksu_hide_running || nksu_hide_hooked) {
		ret = nksu_hide_disable();
	}
out:
	mutex_unlock(&nksu_hide_mutex);
	return ret;
}

static int nksu_hide_feature_set(u32 value)
{
	return nksu_hide_apply(value);
}

static const struct nksu_feature nksu_hide_feature = {
	.id = NKSU_FEATURE_SELINUX_HIDE,
	.name = "selinux_hide",
	.get = nksu_hide_feature_get,
	.set = nksu_hide_feature_set,
};

int nksu_selinux_hide_init(void)
{
	return nksu_feature_register(&nksu_hide_feature);
}

void nksu_selinux_hide_exit(void)
{
	int ret;

	mutex_lock(&nksu_hide_mutex);
	ret = nksu_hide_disable();
	if (ret) {
		pr_emerg("cannot restore SELinux hiding hooks, keeping state: %d\n", ret);
		mutex_unlock(&nksu_hide_mutex);
		return;
	}

	nksu_clean_policy_release();

	/*
	 * Open status fds/mmaps may still reference this page and the stock
	 * file_operations has no release hook.
	 */
	mutex_lock(&NKSU_STATUS_LOCK_OBJ);
	fake_status = NULL;
	mutex_unlock(&NKSU_STATUS_LOCK_OBJ);
	mutex_unlock(&nksu_hide_mutex);
}
