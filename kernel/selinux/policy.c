// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * SELinux policy lifecycle and NekoSU's static rule set.
 *
 * The live policy is cloned into a fully private working copy (policydb,
 * sidtab and class map) before any rule is injected.  The untouched original
 * is kept aside for the hiding feature and restored on unload; because the
 * working copy owns its own sidtab, SIDs created for NekoSU-only types never
 * enter the clean policy and the working copy can be destroyed safely once it
 * has been unpublished.
 *
 * Locking: selinux_state.policy_mutex protects the policy pointer; readers use
 * RCU.  Policy changes are published through avc_reset() under that lock.
 */

#include "klog.h"
#include "guards.h"

#include <linux/err.h>
#include <linux/errno.h>
#include <linux/gfp.h>
#include <linux/mm.h>
#include <linux/mutex.h>
#include <linux/printk.h>
#include <linux/rcupdate.h>
#include <linux/slab.h>
#include <linux/spinlock.h>
#include <linux/string.h>
#include <linux/version.h>
#include <linux/vmalloc.h>

#include "security.h"
#include "ss/avtab.h"
#include "ss/ebitmap.h"
#include "ss/hashtab.h"
#include "ss/policydb.h"
#include "ss/services.h"
#include "ss/sidtab.h"

#include "selinux/policy.h"
#include "selinux/rule.h"
#include "selinux/selinux.h"
#include "lib/symbol/symbol.h"

/*
 * Policy-change notifications normally also invalidate the NetLabel cache and
 * remeasure the policy with IMA.  Both are optional (CONFIG_NETLABEL/CONFIG_IMA
 * vary across kernels), so resolve and call them only when present.
 */
extern typeof(selinux_state) *nksu_selinux_state;
typedef void (*nksu_netlbl_invalidate_fn)(void);
static nksu_netlbl_invalidate_fn nksu_netlbl_invalidate_p;
#if LINUX_VERSION_CODE < KERNEL_VERSION(6, 4, 0)
typedef void (*nksu_ima_measure_locked_fn)(struct selinux_state *state);
#else
typedef void (*nksu_ima_measure_locked_fn)(void);
#endif
static nksu_ima_measure_locked_fn nksu_ima_measure_locked_p;

static void __nocfi nksu_call_netlbl_invalidate(void)
{
	nksu_netlbl_invalidate_fn fn = READ_ONCE(nksu_netlbl_invalidate_p);

	if (fn)
		fn();
}

static void __nocfi nksu_call_ima_measure_locked(void *state)
{
	nksu_ima_measure_locked_fn fn = READ_ONCE(nksu_ima_measure_locked_p);

	if (!fn)
		return;
#if LINUX_VERSION_CODE < KERNEL_VERSION(6, 4, 0)
	fn((struct selinux_state *)state);
#else
	(void)state;
	fn();
#endif
}

static void nksu_policy_notify_optional(void)
{
	if (!READ_ONCE(nksu_netlbl_invalidate_p)) {
		nksu_netlbl_invalidate_fn fn =
			(nksu_netlbl_invalidate_fn)NKSU_KSYM_TRY_LOOKUP(
				"selinux_netlbl_cache_invalidate");

		if (fn)
			WRITE_ONCE(nksu_netlbl_invalidate_p, fn);
	}
	if (!READ_ONCE(nksu_ima_measure_locked_p)) {
		nksu_ima_measure_locked_fn fn =
			(nksu_ima_measure_locked_fn)NKSU_KSYM_TRY_LOOKUP(
				"selinux_ima_measure_state_locked");

		if (fn)
			WRITE_ONCE(nksu_ima_measure_locked_p, fn);
	}
	nksu_call_netlbl_invalidate();
	nksu_call_ima_measure_locked(nksu_selinux_state);
}

/* Last: redirects unexported symbols through the compat pointers. */
#include "lib/symbol/symbol_compat.h"

/* The untouched pre-NekoSU policy and the installed working copy. */
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
static struct selinux_policy *nksu_orig_policy __read_mostly;
static struct selinux_policy *nksu_work_policy __read_mostly;

struct selinux_policy *nksu_orig_policy_get(void)
{
	return READ_ONCE(nksu_orig_policy);
}
#else
/*
 * 4.9 keeps the policy tables directly in struct selinux_ss.  The original
 * policydb is saved aside and the working deep copy is swapped into the live
 * ss in place, so the ss pointer (and its status page / locks) never changes.
 */
static struct policydb *nksu_orig_pdb __read_mostly;

struct policydb *nksu_orig_policy_get(void)
{
	return READ_ONCE(nksu_orig_pdb);
}
#endif

/* Bound the allocation slack used when serialising a policy. */
#define NKSU_POLICY_BLOB_SLACK (4 * 1024)
#define NKSU_POLICY_CONFIG_OFFSET 20 /* 4 * 2 + 8 + 4 in the policy header */

/*
 * policydb_write() drops the Android netlink config bits, but the running
 * policy needs them after the serialise/parse round-trip.  Restore them in
 * the serialised header before handing the blob to policydb_read().
 */
static void nksu_policy_restore_config(void *data, size_t len, const struct policydb *pdb)
{
#if LINUX_VERSION_CODE < KERNEL_VERSION(6, 18, 0)
	u32 *config;

	if (len < NKSU_POLICY_CONFIG_OFFSET + sizeof(u32))
		return;

	config = (u32 *)((unsigned long)data + NKSU_POLICY_CONFIG_OFFSET);
	if (pdb->android_netlink_route)
		*config |= POLICYDB_CONFIG_ANDROID_NETLINK_ROUTE;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 0, 0)
	if (pdb->android_netlink_getneigh)
		*config |= POLICYDB_CONFIG_ANDROID_NETLINK_GETNEIGH;
#endif
#else
	(void)data;
	(void)len;
	(void)pdb;
#endif
}

/*
 * A fresh sidtab containing the same entries, with the same SID numbers, as
 * @src.  Initial SIDs are copied first and dynamic entries are re-inserted in
 * SID order; sidtab_context_to_sid() assigns the same contiguous values.
 */
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
static struct sidtab *nksu_sidtab_dup(struct sidtab *src)
{
	struct sidtab *dst;
	u32 i, count;
	int ret;

	dst = kzalloc(sizeof(*dst), GFP_KERNEL);
	if (!dst)
		return ERR_PTR(-ENOMEM);

	ret = sidtab_init(dst);
	if (ret)
		goto err_free;

	for (i = 0; i < SECINITSID_NUM; i++) {
		if (!src->isids[i].set)
			continue;
		ret = sidtab_set_initial(dst, i + 1, &src->isids[i].entry.context);
		if (ret)
			goto err_destroy;
	}

	count = smp_load_acquire(&src->count);
	for (i = 0; i < count; i++) {
		struct sidtab_entry *entry;
		u32 old_sid = i + SECINITSID_NUM + 1;
		u32 new_sid;

		entry = sidtab_search_entry_force(src, old_sid);
		if (!entry) {
			/* Older kernels without the force variant. */
			entry = sidtab_search_entry(src, old_sid);
			if (entry && entry->sid != old_sid)
				entry = NULL;
		}
		if (!entry || entry->sid != old_sid) {
			pr_err("sidtab entry %u missing during clone\n", old_sid);
			ret = -EIO;
			goto err_destroy;
		}

		ret = sidtab_context_to_sid(dst, &entry->context, &new_sid);
		if (ret)
			goto err_destroy;
		if (new_sid != old_sid) {
			pr_err("sidtab clone moved SID %u to %u\n", old_sid, new_sid);
			ret = -EINVAL;
			goto err_destroy;
		}
	}

	return dst;

err_destroy:
	sidtab_destroy(dst);
err_free:
	kfree(dst);
	return ERR_PTR(ret);
}

static void nksu_policy_free(struct selinux_policy *pol)
{
	if (!pol)
		return;
	sidtab_destroy(pol->sidtab);
	kfree(pol->sidtab);
	kfree(pol->map.mapping);
	policydb_destroy(&pol->policydb);
	kfree(pol);
}

/*
 * Copy a selinux_policy through the policydb serialiser and its class map.
 * @share_sidtab keeps the old sidtab shared (used by runtime working-copy
 * replacements, so SIDs stay valid across the swap); otherwise the sidtab is
 * cloned privately (used once at boot to isolate the clean policy).
 */
static struct selinux_policy *nksu_policy_dup(struct selinux_policy *old_pol, bool share_sidtab)
{
	struct policydb *old_pdb = &old_pol->policydb;
	struct selinux_policy *new_pol = NULL;
	struct policy_file fp;
	size_t alloc, len;
	void *data;
	int ret;

	alloc = old_pdb->len + (size_t)old_pdb->p_types.nprim * (sizeof(u32) + sizeof(u64)) +
		NKSU_POLICY_BLOB_SLACK;
	data = vmalloc(alloc);
	if (!data)
		return ERR_PTR(-ENOMEM);

	fp.data = data;
	fp.len = alloc;
	ret = policydb_write(old_pdb, &fp);
	if (ret) {
		pr_err("policydb_write failed: %d\n", ret);
		goto err_data;
	}
	if (fp.len > alloc) {
		ret = -EOVERFLOW;
		goto err_data;
	}
	len = alloc - fp.len;
	nksu_policy_restore_config(data, len, old_pdb);

	new_pol = kzalloc(sizeof(*new_pol), GFP_KERNEL);
	if (!new_pol) {
		ret = -ENOMEM;
		goto err_data;
	}
	new_pol->latest_granting = old_pol->latest_granting;

	new_pol->map.size = old_pol->map.size;
	if (old_pol->map.size) {
		new_pol->map.mapping =
			kmemdup(old_pol->map.mapping,
				old_pol->map.size * sizeof(*old_pol->map.mapping), GFP_KERNEL);
		if (!new_pol->map.mapping) {
			ret = -ENOMEM;
			goto err_policy;
		}
	}

	if (share_sidtab) {
		new_pol->sidtab = old_pol->sidtab;
	} else {
		new_pol->sidtab = nksu_sidtab_dup(old_pol->sidtab);
		if (IS_ERR(new_pol->sidtab)) {
			ret = PTR_ERR(new_pol->sidtab);
			new_pol->sidtab = NULL;
			goto err_policy;
		}
	}

	fp.data = data;
	fp.len = len;
	ret = policydb_read(&new_pol->policydb, &fp);
	if (ret) {
		/* policydb_read() already destroyed its partial state. */
		pr_err("policydb_read failed: %d\n", ret);
		if (!share_sidtab && new_pol->sidtab) {
			sidtab_destroy(new_pol->sidtab);
			kfree(new_pol->sidtab);
		}
		kfree(new_pol->map.mapping);
		kfree(new_pol);
		vfree(data);
		return ERR_PTR(ret);
	}
	new_pol->policydb.len = len;

	vfree(data);
	return new_pol;

err_policy:
	if (!share_sidtab && new_pol->sidtab) {
		sidtab_destroy(new_pol->sidtab);
		kfree(new_pol->sidtab);
	}
	kfree(new_pol->map.mapping);
	kfree(new_pol);
	return ERR_PTR(ret);

err_data:
	vfree(data);
	return ERR_PTR(ret);
}

/*
 * The runtime working policy shares its sidtab between successive clones so
 * SIDs resolved under one version remain valid after the next one is
 * published.  Only the policydb and class map belong to each individual copy.
 */
static void nksu_policy_free_shared(struct selinux_policy *pol)
{
	if (!pol)
		return;
	kfree(pol->map.mapping);
	policydb_destroy(&pol->policydb);
	kfree(pol);
}

void nksu_work_policy_free(struct selinux_policy *pol)
{
	nksu_policy_free_shared(pol);
}

/*
 * Clone the live working policy for off-line mutation.  Callers must not hold
 * policy_mutex; the clone is not published until nksu_work_policy_install().
 */
struct selinux_policy *nksu_work_policy_dup(void)
{
	struct selinux_policy *live, *clone;

	guard(nksu_mutex)(&selinux_state.policy_mutex);
	live = rcu_dereference_protected(selinux_state.policy,
					 lockdep_is_held(&selinux_state.policy_mutex));
	if (!live || !nksu_orig_policy || live != nksu_work_policy)
		return ERR_PTR(-EAGAIN);

	clone = nksu_policy_dup(live, true);
	return clone;
}

/*
 * Publish a fully built working policy in place of the previous one, matching
 * SELinux's policy commit model: swap under policy_mutex, wait for an RCU
 * grace period, then free the old policy.  @new_pol is consumed either way.
 */
int nksu_work_policy_install(struct selinux_policy *new_pol)
{
	struct selinux_policy *old;

	if (!new_pol)
		return -EINVAL;

	mutex_lock(&selinux_state.policy_mutex);
	old = rcu_dereference_protected(selinux_state.policy,
					lockdep_is_held(&selinux_state.policy_mutex));
	if (!old || !nksu_orig_policy || old != nksu_work_policy ||
	    new_pol->sidtab != old->sidtab) {
		mutex_unlock(&selinux_state.policy_mutex);
		nksu_policy_free_shared(new_pol);
		return -EAGAIN;
	}

	rcu_assign_pointer(selinux_state.policy, new_pol);
	WRITE_ONCE(nksu_work_policy, new_pol);
	mutex_unlock(&selinux_state.policy_mutex);

	synchronize_rcu();
	nksu_policy_free_shared(old);
	return 0;
}
#endif /* >= 5.7 */

#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 7, 0)
/*
 * Clone the live policy while holding only the read lock for the actual
 * serializer copy (policydb_write() cannot sleep), then parse it back with
 * allocation permitted.  Used by the 4.9 rule engine, which must not allocate
 * under the policy write lock.
 */
struct policydb *nksu_policydb_dup_live(void)
{
	struct policydb *new_pdb;
	struct policy_file fp;
	size_t alloc, need;
	void *data;
	u32 netlink_route;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 0, 0)
	u32 netlink_getneigh;
#endif
	int ret, attempt;

	if (!selinux_state.ss)
		return ERR_PTR(-ENOENT);

	for (attempt = 0; attempt < 3; attempt++) {
		alloc = selinux_state.ss->policydb.len +
			(size_t)selinux_state.ss->policydb.p_types.nprim *
				(sizeof(u32) + sizeof(u64)) +
			NKSU_POLICY_BLOB_SLACK;
		data = vmalloc(alloc);
		if (!data)
			return ERR_PTR(-ENOMEM);

		read_lock(&selinux_state.ss->policy_rwlock);
		need = selinux_state.ss->policydb.len +
		       (size_t)selinux_state.ss->policydb.p_types.nprim *
			       (sizeof(u32) + sizeof(u64));
		if (need > alloc) {
			read_unlock(&selinux_state.ss->policy_rwlock);
			vfree(data);
			continue;
		}
		netlink_route = selinux_state.ss->policydb.android_netlink_route;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 0, 0)
		netlink_getneigh = selinux_state.ss->policydb.android_netlink_getneigh;
#endif
		fp.data = data;
		fp.len = alloc;
		ret = policydb_write(&selinux_state.ss->policydb, &fp);
		read_unlock(&selinux_state.ss->policy_rwlock);
		if (ret) {
			vfree(data);
			return ERR_PTR(ret);
		}
		if (fp.len > alloc) {
			vfree(data);
			return ERR_PTR(-EOVERFLOW);
		}
		alloc -= fp.len;

		if (alloc >= NKSU_POLICY_CONFIG_OFFSET + sizeof(u32)) {
			u32 *config = (u32 *)((unsigned long)data + NKSU_POLICY_CONFIG_OFFSET);

			if (netlink_route)
				*config |= POLICYDB_CONFIG_ANDROID_NETLINK_ROUTE;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 0, 0)
			if (netlink_getneigh)
				*config |= POLICYDB_CONFIG_ANDROID_NETLINK_GETNEIGH;
#endif
		}

		new_pdb = kzalloc(sizeof(*new_pdb), GFP_KERNEL);
		if (!new_pdb) {
			vfree(data);
			return ERR_PTR(-ENOMEM);
		}

		fp.data = data;
		fp.len = alloc;
		ret = policydb_read(new_pdb, &fp);
		vfree(data);
		if (ret) {
			kfree(new_pdb);
			return ERR_PTR(ret);
		}
		new_pdb->len = alloc;
		return new_pdb;
	}

	return ERR_PTR(-EAGAIN);
}

void nksu_policydb_free(struct policydb *pdb)
{
	if (!pdb)
		return;
	policydb_destroy(pdb);
	kfree(pdb);
}

int nksu_policydb_install(struct policydb *new_pdb)
{
	struct policydb *old;
	unsigned long flags;

	if (!new_pdb || !selinux_state.ss) {
		nksu_policydb_free(new_pdb);
		return -EINVAL;
	}

	old = kmalloc(sizeof(*old), GFP_KERNEL);
	if (!old) {
		nksu_policydb_free(new_pdb);
		return -ENOMEM;
	}

	write_lock_irqsave(&selinux_state.ss->policy_rwlock, flags);
	*old = selinux_state.ss->policydb;
	selinux_state.ss->policydb = *new_pdb;
	write_unlock_irqrestore(&selinux_state.ss->policy_rwlock, flags);

	/* The struct container is redundant now; its tables are live. */
	kfree(new_pdb);

	/* Never free the tables kept aside as the clean policy. */
	if (nksu_orig_pdb && old->p_types.table == nksu_orig_pdb->p_types.table) {
		pr_err("refusing to free the clean policy\n");
		kfree(old);
		return 0;
	}

	policydb_destroy(old);
	kfree(old);
	return 0;
}
#endif /* < 5.7 */

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
/*
 * Give a new policy copy the original's policy tables and publish it.  The
 * original is retained untouched for the hiding feature.
 */
int sepolicy_dup_and_apply(void)
{
	struct selinux_policy *orig = NULL, *work;
	struct sidtab *old_sidtab = NULL;
	unsigned long flags;
	int ret;

	scoped_guard(nksu_mutex, &selinux_state.policy_mutex)
	{
		if (nksu_orig_policy) {
			pr_warn("sepolicy already active\n");
			return -EBUSY;
		}

		orig = rcu_dereference_protected(selinux_state.policy,
						 lockdep_is_held(&selinux_state.policy_mutex));
		if (!orig) {
			pr_err("no live SELinux policy\n");
			return -ENOENT;
		}

		/*
		 * Freeze the original sidtab while snapshotting it and swapping
		 * the policy pointer.  Concurrent context lookups then receive
		 * -ESTALE and retry against the new working policy instead of
		 * inserting SIDs that the clone would not know about.
		 */
		old_sidtab = orig->sidtab;
		spin_lock_irqsave(&old_sidtab->lock, flags);
		old_sidtab->frozen = true;
		spin_unlock_irqrestore(&old_sidtab->lock, flags);

		work = nksu_policy_dup(orig, false);
		if (IS_ERR(work)) {
			ret = PTR_ERR(work);
			spin_lock_irqsave(&old_sidtab->lock, flags);
			old_sidtab->frozen = false;
			spin_unlock_irqrestore(&old_sidtab->lock, flags);
			pr_err("policy duplication failed: %d\n", ret);
			return ret;
		}

		WRITE_ONCE(nksu_orig_policy, orig);
		WRITE_ONCE(nksu_work_policy, work);
		rcu_assign_pointer(selinux_state.policy, work);
	}
	synchronize_rcu();

	/* No reader can still hold the old policy pointer. */
	spin_lock_irqsave(&old_sidtab->lock, flags);
	old_sidtab->frozen = false;
	spin_unlock_irqrestore(&old_sidtab->lock, flags);

	pr_info("policy duplicated, working copy installed\n");
	return 0;
}
#else
int sepolicy_dup_and_apply(void)
{
	struct policydb *live, *saved, *work;
	struct policy_file fp;
	size_t alloc;
	void *data;
	int ret;

	if (nksu_orig_pdb) {
		pr_warn("sepolicy already active\n");
		return -EBUSY;
	}
	if (!selinux_state.ss) {
		pr_err("no live SELinux policy\n");
		return -ENOENT;
	}

	live = &selinux_state.ss->policydb;
	saved = kmalloc(sizeof(*saved), GFP_KERNEL);
	if (!saved)
		return -ENOMEM;

	alloc = live->len + (size_t)live->p_types.nprim * (sizeof(u32) + sizeof(u64)) +
		NKSU_POLICY_BLOB_SLACK;
	data = vmalloc(alloc);
	if (!data) {
		kfree(saved);
		return -ENOMEM;
	}

	write_lock_irq(&selinux_state.ss->policy_rwlock);
	*saved = *live;
	fp.data = data;
	fp.len = alloc;
	ret = policydb_write(live, &fp);
	write_unlock_irq(&selinux_state.ss->policy_rwlock);
	if (ret) {
		pr_err("policydb_write failed: %d\n", ret);
		vfree(data);
		kfree(saved);
		return ret;
	}

	{
		size_t len = alloc - fp.len;

		if (len >= NKSU_POLICY_CONFIG_OFFSET + sizeof(u32)) {
			u32 *config = (u32 *)((unsigned long)data + NKSU_POLICY_CONFIG_OFFSET);

			if (saved->android_netlink_route)
				*config |= POLICYDB_CONFIG_ANDROID_NETLINK_ROUTE;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 0, 0)
			if (saved->android_netlink_getneigh)
				*config |= POLICYDB_CONFIG_ANDROID_NETLINK_GETNEIGH;
#endif
		}

		work = kzalloc(sizeof(*work), GFP_KERNEL);
		if (!work) {
			vfree(data);
			kfree(saved);
			return -ENOMEM;
		}

		fp.data = data;
		fp.len = len;
		ret = policydb_read(work, &fp);
		if (ret) {
			pr_err("policydb_read failed: %d\n", ret);
			kfree(work);
			vfree(data);
			kfree(saved);
			return ret;
		}
		work->len = len;
	}
	vfree(data);

	write_lock_irq(&selinux_state.ss->policy_rwlock);
	/* A concurrent reload would have replaced the tables underneath us. */
	if (selinux_state.ss->policydb.p_types.table != saved->p_types.table) {
		write_unlock_irq(&selinux_state.ss->policy_rwlock);
		pr_err("policy reloaded during dup, retrying next boot\n");
		policydb_destroy(work);
		kfree(work);
		kfree(saved);
		return -EAGAIN;
	}
	selinux_state.ss->policydb = *work;
	kfree(work);
	write_unlock_irq(&selinux_state.ss->policy_rwlock);

	nksu_orig_pdb = saved;
	pr_info("policy duplicated, working copy installed\n");
	return 0;
}
#endif

void sepolicy_restore(void)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	struct selinux_policy *work, *orig;
	unsigned long flags;
	bool restored;

	scoped_guard(nksu_mutex, &selinux_state.policy_mutex)
	{
		struct selinux_policy *live;

		if (!nksu_orig_policy) {
			pr_warn("sepolicy restore: nothing to restore\n");
			return;
		}

		live = rcu_dereference_protected(selinux_state.policy,
						 lockdep_is_held(&selinux_state.policy_mutex));
		work = nksu_work_policy;
		orig = nksu_orig_policy;
		restored = (live == work);

		if (restored) {
			/*
			 * Re-publishing the original is a policy change like
			 * any other: carry the working generation over so the
			 * avc_reset() below advances past it instead of rolling
			 * it back, which would stall AVC caching.
			 */
			orig->latest_granting = live->latest_granting;
			spin_lock_irqsave(&live->sidtab->lock, flags);
			live->sidtab->frozen = true;
			spin_unlock_irqrestore(&live->sidtab->lock, flags);
			rcu_assign_pointer(selinux_state.policy, orig);
		} else {
			pr_warn("live policy already replaced, leaving it\n");
		}
		nksu_orig_policy = NULL;
		nksu_work_policy = NULL;
	}
	synchronize_rcu();

	/*
	 * After the RCU grace period no reader can hold the swapped-out copy.
	 * Restored: the original is live again (kernel owns it), free the work
	 * copy.  Not restored: a policy reload already freed the work copy,
	 * and the orphaned original is ours to free.
	 */
	if (restored)
		nksu_policy_free(work);
	else
		nksu_policy_free(orig);
	avc_reset();

	pr_info("original policy restored\n");
#else
	struct sidtab *new_sidtab, *old_sidtab;
	struct policydb old_pdb;
	int rc;

	if (!nksu_orig_pdb) {
		pr_warn("sepolicy restore: nothing to restore\n");
		return;
	}

	/*
	 * The working policy shares the live sidtab, which contains SIDs that
	 * reference injected types absent from the preserved clean policy.
	 * Publishing that policy with those SIDs would index past the clean
	 * type arrays, so build a fresh sidtab for the clean policy; unknown
	 * SIDs then resolve to unlabeled just as with the 5.7+ restore path.
	 */
	new_sidtab = kzalloc(sizeof(*new_sidtab), GFP_KERNEL);
	if (!new_sidtab) {
		pr_err("sepolicy restore: cannot allocate sidtab\n");
		return;
	}
	rc = policydb_load_isids(nksu_orig_pdb, new_sidtab);
	if (rc) {
		pr_err("sepolicy restore: policydb_load_isids failed: %d\n", rc);
		kfree(new_sidtab);
		return;
	}

	write_lock_irq(&selinux_state.ss->policy_rwlock);
	old_pdb = selinux_state.ss->policydb;
	old_sidtab = selinux_state.ss->sidtab;
	selinux_state.ss->policydb = *nksu_orig_pdb;
	selinux_state.ss->sidtab = new_sidtab;
	write_unlock_irq(&selinux_state.ss->policy_rwlock);

	if (old_pdb.p_types.table != nksu_orig_pdb->p_types.table)
		policydb_destroy(&old_pdb);
	/* The write lock drained all readers of the old policy and sidtab. */
	if (old_sidtab && old_sidtab != new_sidtab) {
		sidtab_destroy(old_sidtab);
		kfree(old_sidtab);
	}

	kfree(nksu_orig_pdb);
	nksu_orig_pdb = NULL;

	avc_reset();
	pr_info("original policy restored\n");
#endif
}

/*
 * Resolve a context against the live (working) policy.  Used by the hiding
 * feature after it has validated the context against the clean policy.
 */
int nksu_live_context_to_sid(const char *context, u32 len, u32 *sid)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
	return security_context_to_sid(context, len, sid, GFP_KERNEL);
#else
	return security_context_to_sid(&selinux_state, context, len, sid, GFP_KERNEL);
#endif
}

/*
 * avc_reset — advance the policy generation and publish the change to every
 * SELinux consumer (AVC, netlink, selinuxfs status page, xfrm), matching
 * selinux_notify_policy_change() in ss/services.c.
 */
static void policy_notify_change(u32 seqno)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
	avc_ss_reset(seqno);
#else
	avc_ss_reset(selinux_state.avc, seqno);
#endif
	selnl_notify_policyload(seqno);
#if LINUX_VERSION_CODE < KERNEL_VERSION(6, 4, 0)
	selinux_status_update_policyload(&selinux_state, seqno);
#else
	selinux_status_update_policyload(seqno);
#endif
	nksu_policy_notify_optional();
	selinux_xfrm_notify_policyload();
}

void avc_reset(void)
{
	u32 seqno;

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	struct selinux_policy *pol;

	guard(nksu_mutex)(&selinux_state.policy_mutex);
	pol = rcu_dereference_protected(selinux_state.policy,
					lockdep_is_held(&selinux_state.policy_mutex));
	if (!pol)
		return;
	seqno = ++pol->latest_granting;
	policy_notify_change(seqno);
#else
	unsigned long flags;

	write_lock_irqsave(&selinux_state.ss->policy_rwlock, flags);
	seqno = ++selinux_state.ss->latest_granting;
	write_unlock_irqrestore(&selinux_state.ss->policy_rwlock, flags);
	policy_notify_change(seqno);
#endif
}

/* ---- static rule set (aligned with KernelSU's apply_kernelsu_rules) ---- */

#define ALL NULL

static int add_rule_checked(const char *src, const char *tgt, const char *cls, const char *perm)
{
	int ret = sepolicy_add_rule(src, tgt, cls, perm, AVTAB_ALLOWED, false);

	if (ret)
		pr_err("allow %s %s %s %s failed: %d\n", src ?: "*", tgt ?: "*", cls ?: "*",
		       perm ?: "*", ret);
	return ret;
}

static int add_typeattr_checked(const char *type, const char *attr)
{
	int ret = sepolicy_add_typeattribute(type, attr);

	if (ret)
		pr_err("typeattribute %s %s failed: %d\n", type, attr, ret);
	return ret;
}

static bool xperm_supported(void)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	struct selinux_policy *pol;

	guard(nksu_mutex)(&selinux_state.policy_mutex);
	pol = rcu_dereference_protected(selinux_state.policy,
					lockdep_is_held(&selinux_state.policy_mutex));
	return pol && pol->policydb.policyvers >= POLICYDB_VERSION_XPERMS_IOCTL;
#else
	bool ok;

	read_lock(&selinux_state.ss->policy_rwlock);
	ok = selinux_state.ss->policydb.policyvers >= POLICYDB_VERSION_XPERMS_IOCTL;
	read_unlock(&selinux_state.ss->policy_rwlock);
	return ok;
#endif
}

int load_policy(void)
{
	int ret;

	if (!getenforce())
		pr_info("SELinux was permissive, enabling enforcement\n");

	sepolicy_batch_begin();

	/* Our domain: unconfined, permissive so it can administer /data/adb. */
	ret = sepolicy_add_domain(DOMAIN);
	if (ret) {
		pr_err("cannot add domain %s: %d\n", DOMAIN, ret);
		goto out;
	}
	ret = sepolicy_set_permissive(DOMAIN);
	if (ret) {
		pr_err("cannot make %s permissive: %d\n", DOMAIN, ret);
		goto out;
	}
	ret = add_typeattr_checked(DOMAIN, "mlstrustedsubject");
	if (ret)
		goto out;
	ret = add_typeattr_checked(DOMAIN, "netdomain");
	if (ret)
		goto out;
	ret = add_typeattr_checked(DOMAIN, "bluetoothdomain");
	if (ret)
		goto out;

	/* An unconstrained file type for the daemon's own files. */
	ret = sepolicy_add_type(DOMAIN_FILE);
	if (ret) {
		pr_err("cannot add type %s: %d\n", DOMAIN_FILE, ret);
		goto out;
	}
	ret = add_typeattr_checked(DOMAIN_FILE, "file_type");
	if (ret)
		goto out;
	ret = add_typeattr_checked(DOMAIN_FILE, "mlstrustedobject");
	if (ret)
		goto out;
	ret = add_rule_checked("domain", DOMAIN_FILE, ALL, ALL);
	if (ret)
		goto out;

	/*
	 * Do not grant system_server access to app-owned devpts types.
	 *
	 * cmd/pm output is delivered by system_server through the binder
	 * ShellCallback, which writes to the caller's tty.  Granting
	 * system_server the app devpts types (and lifting their MLS constraint
	 * with mlstrustedobject) makes that work for a root shell, but it also
	 * lets any untrusted app call IPackageManager.shellCommand with its own
	 * PTY and read package paths back -- the permission loophole
	 * NativeTest's predicate looks for.
	 *
	 * The root shell instead gets a fresh pty from the generic devpts type
	 * (ncore's su allocates it and relays the caller's terminal), so
	 * pm/cmd keep working while a fresh app pty stays inaccessible.  Pipes
	 * are unaffected as well.  The explicit rules below mirror the stock
	 * binderservicedomain access and keep the new pty writable if a vendor
	 * policy narrows it.
	 */
	ret = add_rule_checked("system_server", "devpts", "chr_file", "read");
	if (ret)
		goto out;
	ret = add_rule_checked("system_server", "devpts", "chr_file", "write");
	if (ret)
		goto out;
	ret = add_rule_checked("system_server", "devpts", "chr_file", "getattr");
	if (ret)
		goto out;
	ret = add_rule_checked("system_server", "devpts", "chr_file", "ioctl");
	if (ret)
		goto out;

#ifdef CONFIG_NKSU_DEBUG
	ret = add_rule_checked(DOMAIN, ALL, ALL, ALL);
	if (ret)
		goto out;
#endif

	/* Allow any ioctl through extended permissions. */
	if (xperm_supported()) {
		static const char *const xperm_classes[] = {
			"blk_file",
			"fifo_file",
			"chr_file",
			"file",
		};
		unsigned int i;

		for (i = 0; i < ARRAY_SIZE(xperm_classes); i++) {
			ret = sepolicy_add_xperm(DOMAIN, ALL, xperm_classes[i], ALL,
						 AVTAB_XPERMS_ALLOWED, false);
			if (ret) {
				pr_err("xperm for %s failed: %d\n", xperm_classes[i], ret);
				goto out;
			}
		}
	}

	/* Our daemon is started by init. */
	ret = add_rule_checked("init", DOMAIN, ALL, ALL);
	if (ret)
		goto out;

	/* Rules compatible with Magisk/KernelSU's sepolicy set. */
	{
		static const struct {
			const char *src, *tgt, *cls, *perm;
		} rules[] = {
			{ "servicemanager", DOMAIN, "dir", "search" },
			{ "servicemanager", DOMAIN, "dir", "read" },
			{ "servicemanager", DOMAIN, "file", "open" },
			{ "servicemanager", DOMAIN, "file", "read" },
			{ "servicemanager", DOMAIN, "process", "getattr" },
			{ "domain", DOMAIN, "process", "sigchld" },

			{ "logd", DOMAIN, "dir", "search" },
			{ "logd", DOMAIN, "file", "read" },
			{ "logd", DOMAIN, "file", "open" },
			{ "logd", DOMAIN, "file", "getattr" },

			{ "domain", DOMAIN, "fd", "use" },
			{ "domain", DOMAIN, "fifo_file", "write" },
			{ "domain", DOMAIN, "fifo_file", "read" },
			{ "domain", DOMAIN, "fifo_file", "open" },
			{ "domain", DOMAIN, "fifo_file", "getattr" },
			{ "domain", DOMAIN, "unix_stream_socket", "read" },
			{ "domain", DOMAIN, "unix_stream_socket", "write" },
			{ "domain", DOMAIN, "unix_stream_socket", "connectto" },
			{ "domain", DOMAIN, "unix_stream_socket", "getopt" },
			{ "domain", DOMAIN, "unix_stream_socket", "getattr" },

			{ "domain", DOMAIN, "memfd_file", "execute" },
			{ "domain", DOMAIN, "memfd_file", "getattr" },
			{ "domain", DOMAIN, "memfd_file", "map" },
			{ "domain", DOMAIN, "memfd_file", "read" },
			{ "domain", DOMAIN, "memfd_file", "write" },

			{ "hwservicemanager", DOMAIN, "dir", "search" },
			{ "hwservicemanager", DOMAIN, "file", "read" },
			{ "hwservicemanager", DOMAIN, "file", "open" },
			{ "hwservicemanager", DOMAIN, "process", "getattr" },

			{ "domain", DOMAIN, "binder", ALL },

			{ "system_server", DOMAIN, "process", "getpgid" },
			{ "system_server", DOMAIN, "process", "sigkill" },
		};
		unsigned int i;

		for (i = 0; i < ARRAY_SIZE(rules); i++) {
			ret = add_rule_checked(rules[i].src, rules[i].tgt, rules[i].cls,
					       rules[i].perm);
			if (ret)
				goto out;
		}
	}

	ret = 0;
out:
	sepolicy_batch_end();
	if (!ret)
		pr_info("policy for domain '%s' loaded\n", DOMAIN);
	return ret;
}

int sepolicy_init(void)
{
	return load_policy();
}

void sepolicy_exit(void)
{
	pr_info("sepolicy exit\n");
}
