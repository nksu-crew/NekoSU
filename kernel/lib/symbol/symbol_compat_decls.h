/* SPDX-License-Identifier: GPL-3.0-or-later */
#ifndef NKSU_SYMBOL_COMPAT_DECLS_H
#define NKSU_SYMBOL_COMPAT_DECLS_H

/*
 * Declarations for the unexported-symbol indirection layer.
 *
 * Problem: these symbols are no longer exported on GKI/KMI kernels. A direct
 * reference makes the module fail to load with "Unknown symbol ... (err -2)".
 *
 * Approach: for each function symbol declare a pointer of the same type, fill
 * it at load time via nksu_ksym_lookup(), and call it through a __nocfi
 * wrapper.  Data symbols get a pointer that is dereferenced directly.  This
 * removes the relocation so unexported symbols can still be called.
 *
 *   NKSU_SYMBOL_FN(...);   // declares nksu_<name> and nksu_<name>_fn
 *   extern typeof(selinux_state) *nksu_selinux_state;  // data pointer
 *
 * This header only declares the pointers and wrappers; symbol_compat.h adds
 * the name redirection for the callers.  symbol_compat.c includes this header
 * directly, because it must keep the real spellings when it defines the
 * pointers and resolves the symbols.
 */

#include <linux/types.h>
#include <linux/version.h>
#include <linux/fs.h>
#include <linux/shmem_fs.h>
#include <linux/namei.h>
#include <linux/dcache.h>
#include <linux/xattr.h>
#include <linux/sched.h>
#if LINUX_VERSION_CODE >= KERNEL_VERSION(4, 12, 0)
#include <linux/sched/task.h>
#include <linux/sched/signal.h>
#endif
#include <linux/binfmts.h>
#include <linux/cred.h>
#include <linux/nsproxy.h>
#include <linux/fs_struct.h>
#include <linux/initrd.h>
#include <linux/fsnotify_backend.h>
#include <linux/uidgid.h>
#include <linux/user_namespace.h>
#include <linux/syscalls.h>
#include <linux/task_work.h>
#include <linux/pid.h>
#include <asm/fixmap.h>
#include <linux/seccomp.h>
#include <crypto/akcipher.h>
#include <linux/btf.h>
#include <linux/kallsyms.h>
#include <linux/kprobes.h>
#include <linux/idr.h>
#include <linux/mount.h>

#include "kernel_compat.h"

#include "security.h"
#include "ss/policydb.h"
#include "ss/services.h"
#include "ss/avtab.h"
#include "ss/symtab.h"
#include "ss/hashtab.h"
#include "ss/ebitmap.h"
#include "ss/constraint.h"
#include "ss/conditional.h"
#include "ss/mls.h"
#include "ss/sidtab.h"
#include "avc.h"
#include "avc_ss.h"
#include "xfrm.h"
#include "objsec.h"

/*
 * A resolved function symbol must be called from a __nocfi wrapper: the
 * indirect call is CFI-checked in the caller, and the module's function type
 * hash need not match the running kernel's.  Keeping the indirect call in one
 * wrapper also means individual .c files no longer need a file-wide
 * no_sanitize("cfi") pragma.
 *
 * Each invocation declares nksu_<name> using the kernel's own prototype and
 * defines nksu_<name>_fn, which symbol_compat.h redirects the original name
 * to.  _params declares the wrapper's parameters and _args forwards them to
 * the resolved pointer.
 */
#define NKSU_SYMBOL_FN(_ret, _name, _params, _args)          \
	extern typeof(_name) *nksu_##_name;                  \
	static inline __nocfi _ret nksu_##_name##_fn _params \
	{                                                    \
		return nksu_##_name _args;                   \
	}

#define NKSU_SYMBOL_VOID_FN(_name, _params, _args)           \
	extern typeof(_name) *nksu_##_name;                  \
	static inline __nocfi void nksu_##_name##_fn _params \
	{                                                    \
		nksu_##_name _args;                          \
	}

#define NKSU_SYMBOL_NORETURN_VOID_FN(_name, _params, _args)             \
	extern typeof(_name) *nksu_##_name;                             \
	static inline __nocfi void __noreturn nksu_##_name##_fn _params \
	{                                                               \
		nksu_##_name _args;                                     \
	}

/* Optional symbols: the wrapper is a no-op/returns _absent when unresolved. */
#define NKSU_SYMBOL_FN_OPTIONAL(_ret, _name, _params, _args, _absent) \
	extern typeof(_name) *nksu_##_name;                           \
	static inline __nocfi _ret nksu_##_name##_fn _params          \
	{                                                             \
		if (!nksu_##_name)                                    \
			return _absent;                               \
		return nksu_##_name _args;                            \
	}

#define NKSU_SYMBOL_VOID_FN_OPTIONAL(_name, _params, _args)  \
	extern typeof(_name) *nksu_##_name;                  \
	static inline __nocfi void nksu_##_name##_fn _params \
	{                                                    \
		if (!nksu_##_name)                           \
			return;                              \
		nksu_##_name _args;                          \
	}

/*
 * Hashtab primitives.  They are symbols below 5.9; from 5.9 on the search and
 * insert helpers are header inlines over __hashtab_insert.  On < 5.7
 * symtab_search()/symtab_insert() do not exist either, and the local helpers
 * below reach the hashtab functions instead.
 */
#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 9, 0)
NKSU_SYMBOL_FN(void *, hashtab_search, (struct hashtab * h, const void *k), (h, k))
NKSU_SYMBOL_FN(int, hashtab_insert, (struct hashtab * h, void *k, void *d), (h, k, d))
#endif
NKSU_SYMBOL_VOID_FN(hashtab_destroy, (struct hashtab * h), (h))
NKSU_SYMBOL_FN(int, hashtab_map,
	       (struct hashtab * h, int (*apply)(void *k, void *d, void *args), void *args),
	       (h, apply, args))
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 9, 0)
NKSU_SYMBOL_FN(int, __hashtab_insert,
	       (struct hashtab * h, struct hashtab_node **dst, void *key, void *datum),
	       (h, dst, key, datum))
#endif
/*
 * 6.4 dropped the struct selinux_state argument from the helpers and removed
 * some of them outright; hide.c only calls the raw ones below 6.4 (6.4+ goes
 * through its own vendored engine), so the wrappers below are for < 6.4.
 */
#if LINUX_VERSION_CODE < KERNEL_VERSION(6, 4, 0)
NKSU_SYMBOL_FN(int, security_context_str_to_sid,
	       (struct selinux_state * state, const char *scontext, u32 *out_sid, gfp_t gfp),
	       (state, scontext, out_sid, gfp))
#endif

/*
 * File primitives for the module's own state files (feature registry, profile
 * store, packages.xml, /sys/kernel/vmcoreinfo) and for the symbol resolver's
 * bootstrap. The target kernel exports these only into its GKI VFS namespace,
 * so a direct reference is invisible to us and the module fails to load.
 */
#if LINUX_VERSION_CODE < KERNEL_VERSION(4, 14, 0)
NKSU_SYMBOL_FN(int, kernel_read,
	       (struct file * file, loff_t offset, char *addr, unsigned long count),
	       (file, offset, addr, count))
NKSU_SYMBOL_FN(ssize_t, kernel_write,
	       (struct file * file, const char *buf, size_t count, loff_t pos),
	       (file, buf, count, pos))
#else
NKSU_SYMBOL_FN(ssize_t, kernel_read, (struct file * file, void *buf, size_t count, loff_t *pos),
	       (file, buf, count, pos))
NKSU_SYMBOL_FN(ssize_t, kernel_write,
	       (struct file * file, const void *buf, size_t count, loff_t *pos),
	       (file, buf, count, pos))
#endif

/* Task-list lock for the manager's process snapshot (manager.c). */
extern typeof(tasklist_lock) *nksu_tasklist_lock;

/*
 * Positional file I/O with the modern (buf, count, loff_t *) signature: 4.9
 * passes the offset by value and returns it separately, so translate here and
 * keep every call site identical across versions.
 */
static inline ssize_t nksu_kread(struct file *file, void *buf, size_t count, loff_t *pos)
{
#if LINUX_VERSION_CODE < KERNEL_VERSION(4, 14, 0)
	int ret = nksu_kernel_read_fn(file, *pos, (char *)buf, count);

	if (ret > 0)
		*pos += ret;
	return ret;
#else
	return nksu_kernel_read_fn(file, buf, count, pos);
#endif
}

static inline ssize_t nksu_kwrite(struct file *file, const void *buf, size_t count, loff_t *pos)
{
#if LINUX_VERSION_CODE < KERNEL_VERSION(4, 14, 0)
	ssize_t ret = nksu_kernel_write_fn(file, (const char *)buf, count, *pos);

	if (ret > 0)
		*pos += ret;
	return ret;
#else
	return nksu_kernel_write_fn(file, buf, count, pos);
#endif
}

#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 7, 0)
static inline void *nksu_symtab_search(struct symtab *s, const char *name)
{
	if (!s || !s->table || !nksu_hashtab_search)
		return NULL;
	return nksu_hashtab_search_fn(s->table, name);
}

static inline int nksu_symtab_insert(struct symtab *s, char *name, void *datum)
{
	int rc;

	if (!s || !s->table || !nksu_hashtab_insert)
		return -EINVAL;
	rc = nksu_hashtab_insert_fn(s->table, name, datum);
	if (!rc)
		s->nprim++;
	return rc;
}
#endif

/* The spawn helper waits for the initramfs before exec (spawn/spawn.c). */
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 13, 0)
NKSU_SYMBOL_VOID_FN(wait_for_initramfs, (void), ())
#endif

/*
 * fsnotify_add_inode_mark() is a header inline that forwards to the unexported
 * fsnotify_add_mark(), so the relocation lands on the call site: attach inode
 * marks through this wrapper instead.  4.9 always goes through the raw
 * fsnotify_add_mark() signature instead (see manager/manager.c).
 */
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 4, 0)
int nksu_fsnotify_add_inode_mark(struct fsnotify_mark *mark, struct inode *inode, int add_flags);
#endif

/*
 * spawn primitives (kernel/spawn/spawn.c). None of these is exported on GKI, and they
 * are exactly what a self-contained call_usermodehelper replacement needs:
 * spawn a task, exec a program in it, wait for it, reset its handlers.
 * 4.9 has neither kernel_execve() nor kernel_wait(); the equivalent
 * do_execve(getname_kernel())/sys_wait4() pair is used there instead.
 */
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
NKSU_SYMBOL_FN(pid_t, kernel_thread,
	       (int (*fn)(void *), void *arg, const char *name, unsigned long flags),
	       (fn, arg, name, flags))
#else
NKSU_SYMBOL_FN(pid_t, kernel_thread, (int (*fn)(void *), void *arg, unsigned long flags),
	       (fn, arg, flags))
#endif
NKSU_SYMBOL_NORETURN_VOID_FN(do_exit, (long code), (code))
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 10, 0)
NKSU_SYMBOL_FN(int, kernel_execve,
	       (const char *filename, const char *const *argv, const char *const *envp),
	       (filename, argv, envp))
NKSU_SYMBOL_FN(int, kernel_wait, (pid_t pid, int *stat), (pid, stat))
#else
NKSU_SYMBOL_FN(int, do_execve,
	       (struct filename * filename, const char __user *const __user *argv,
		const char __user *const __user *envp),
	       (filename, argv, envp))
NKSU_SYMBOL_FN(struct filename *, getname_kernel, (const char *filename), (filename))
NKSU_SYMBOL_FN(long, sys_wait4,
	       (pid_t pid, int __user *stat_addr, int options, struct rusage __user *ru),
	       (pid, stat_addr, options, ru))
#endif
NKSU_SYMBOL_VOID_FN(flush_signal_handlers, (struct task_struct * t, int force_default),
		    (t, force_default))

/* data symbol (pointer, dereferenced by the macro) */
extern typeof(selinux_state) *nksu_selinux_state;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 1, 0)
extern typeof(selinux_blob_sizes) *nksu_selinux_blob_sizes;
#endif
extern typeof(init_nsproxy) *nksu_init_nsproxy;

NKSU_SYMBOL_VOID_FN(__set_fixmap, (enum fixed_addresses idx, phys_addr_t phys, pgprot_t prot),
		    (idx, phys, prot))
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 8, 0)
NKSU_SYMBOL_FN(long, copy_to_kernel_nofault, (void *dst, const void *src, size_t size),
	       (dst, src, size))
#else
NKSU_SYMBOL_FN(long, probe_kernel_write, (void *dst, const void *src, size_t size),
	       (dst, src, size))
#define copy_to_kernel_nofault(dst, src, size) nksu_probe_kernel_write_fn((dst), (src), (size))
#endif

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 9, 0)
/* Needed for typeof(path_umount) on kernels whose headers do not declare it. */
extern int path_umount(struct path *path, int flags);
#endif

NKSU_SYMBOL_FN(struct user_struct *, alloc_uid, (kuid_t kuid), (kuid))
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 14, 0)
NKSU_SYMBOL_FN(int, set_cred_ucounts, (struct cred * new), (new))
#endif
NKSU_SYMBOL_VOID_FN(switch_task_namespaces, (struct task_struct * p, struct nsproxy *new), (p, new))
NKSU_SYMBOL_FN(struct file *, filp_open, (const char *filename, int flags, umode_t mode),
	       (filename, flags, mode))
NKSU_SYMBOL_FN(struct file *, shmem_file_setup,
	       (const char *name, loff_t size, unsigned long flags), (name, size, flags))
NKSU_SYMBOL_FN(int, iterate_dir, (struct file * file, struct dir_context *ctx), (file, ctx))
/*
 * VFS helpers for the ncore bootstrap (manager/manager.c).  Like the rest,
 * these must not be called through the raw pointer: the module's CFI type
 * hash for a symbol resolved by kallsyms need not match the one vmlinux
 * emitted, and the checked indirect call then panics the boot:
 *
 *     CFI failure (target: lookup_one_len+0x0/0x1ac)
 *      kdir_mkdir_p+0x23c/0x2e0 [nksu]
 *
 * vfs_mkdir()/vfs_unlink() gained the mount-namespace argument in 5.12 and
 * the mnt_idmap argument in 6.3; the call sites in manager.c use the same
 * three variants.
 */
NKSU_SYMBOL_FN(struct dentry *, lookup_one_len, (const char *name, struct dentry *base, int len),
	       (name, base, len))
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 3, 0)
NKSU_SYMBOL_FN(int, vfs_mkdir,
	       (struct mnt_idmap * idmap, struct inode *dir, struct dentry *dentry, umode_t mode),
	       (idmap, dir, dentry, mode))
NKSU_SYMBOL_FN(int, vfs_unlink,
	       (struct mnt_idmap * idmap, struct inode *dir, struct dentry *dentry,
		struct inode **delegated_inode),
	       (idmap, dir, dentry, delegated_inode))
#elif LINUX_VERSION_CODE >= KERNEL_VERSION(5, 12, 0)
NKSU_SYMBOL_FN(int, vfs_mkdir,
	       (struct user_namespace * mnt_userns, struct inode *dir, struct dentry *dentry,
		umode_t mode),
	       (mnt_userns, dir, dentry, mode))
NKSU_SYMBOL_FN(int, vfs_unlink,
	       (struct user_namespace * mnt_userns, struct inode *dir, struct dentry *dentry,
		struct inode **delegated_inode),
	       (mnt_userns, dir, dentry, delegated_inode))
#else
NKSU_SYMBOL_FN(int, vfs_mkdir, (struct inode * dir, struct dentry *dentry, umode_t mode),
	       (dir, dentry, mode))
NKSU_SYMBOL_FN(int, vfs_unlink,
	       (struct inode * dir, struct dentry *dentry, struct inode **delegated_inode),
	       (dir, dentry, delegated_inode))
#endif
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 3, 0)
NKSU_SYMBOL_FN(int, notify_change,
	       (struct mnt_idmap * idmap, struct dentry *dentry, struct iattr *attr,
		struct inode **delegated_inode),
	       (idmap, dentry, attr, delegated_inode))
#elif LINUX_VERSION_CODE >= KERNEL_VERSION(5, 12, 0)
NKSU_SYMBOL_FN(int, notify_change,
	       (struct user_namespace * mnt_userns, struct dentry *dentry, struct iattr *attr,
		struct inode **delegated_inode),
	       (mnt_userns, dentry, attr, delegated_inode))
#else
NKSU_SYMBOL_FN(int, notify_change,
	       (struct dentry * dentry, struct iattr *attr, struct inode **delegated_inode),
	       (dentry, attr, delegated_inode))
#endif
NKSU_SYMBOL_FN(struct task_struct *, find_task_by_vpid, (pid_t nr), (nr))
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 8, 0)
NKSU_SYMBOL_FN(int, task_work_add,
	       (struct task_struct * task, struct callback_head *work,
		enum task_work_notify_mode notify),
	       (task, work, notify))
#else
NKSU_SYMBOL_FN(int, task_work_add,
	       (struct task_struct * task, struct callback_head *work, bool notify),
	       (task, work, notify))
#endif
NKSU_SYMBOL_VOID_FN(change_pid, (struct task_struct * task, enum pid_type type, struct pid *pid),
		    (task, type, pid))
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 9, 0)
NKSU_SYMBOL_FN(int, path_umount, (struct path * path, int flags), (path, flags))
NKSU_SYMBOL_FN(int, mnt_want_write, (struct vfsmount * mnt), (mnt))
NKSU_SYMBOL_VOID_FN(mnt_drop_write, (struct vfsmount * mnt), (mnt))
#else
NKSU_SYMBOL_FN(long, sys_umount, (char __user *name, int flags), (name, flags))
#endif
NKSU_SYMBOL_VOID_FN(free_uid, (struct user_struct * up), (up))
NKSU_SYMBOL_FN(int, commit_creds, (struct cred * new), (new))
NKSU_SYMBOL_VOID_FN(abort_creds, (struct cred * new), (new))
NKSU_SYMBOL_FN(struct group_info *, groups_alloc, (int gidsetsize), (gidsetsize))
NKSU_SYMBOL_VOID_FN(set_groups, (struct cred * new, struct group_info *group_info),
		    (new, group_info))
NKSU_SYMBOL_FN(int, unshare_fs_struct, (void), ())

/*
 * SELinux internals.  These symbols are called by the policy/rule engine in
 * tight loops; keep their indirect calls in the same __nocfi wrappers so the
 * engine files can drop their file-wide CFI opt-outs too.
 */
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
NKSU_SYMBOL_FN(void *, symtab_search, (struct symtab * s, const char *name), (s, name))
NKSU_SYMBOL_FN(int, symtab_insert, (struct symtab * s, char *name, void *datum), (s, name, datum))
#endif
NKSU_SYMBOL_FN(struct avtab_node *, avtab_search_node, (struct avtab * h, struct avtab_key *key),
	       (h, key))
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 6, 0)
NKSU_SYMBOL_FN(struct avtab_node *, avtab_search_node_next, (struct avtab_node * node, u16 tclass),
	       (node, tclass))
#else
NKSU_SYMBOL_FN(struct avtab_node *, avtab_search_node_next, (struct avtab_node * node, int tclass),
	       (node, tclass))
#endif
NKSU_SYMBOL_FN(struct avtab_node *, avtab_insert_nonunique,
	       (struct avtab * h, struct avtab_key *key, struct avtab_datum *datum),
	       (h, key, datum))
NKSU_SYMBOL_FN(int, avtab_alloc, (struct avtab * h, u32 nr), (h, nr))
NKSU_SYMBOL_VOID_FN(avtab_destroy, (struct avtab * h), (h))
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 9, 0)
NKSU_SYMBOL_FN(struct filename_trans_datum *, policydb_filenametr_search,
	       (struct policydb * p, struct filename_trans_key *key), (p, key))
#endif
NKSU_SYMBOL_FN(int, policydb_write, (struct policydb * p, void *fp), (p, fp))
NKSU_SYMBOL_FN(int, policydb_read, (struct policydb * p, void *fp), (p, fp))
NKSU_SYMBOL_VOID_FN(policydb_destroy, (struct policydb * p), (p))
#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 7, 0)
NKSU_SYMBOL_FN_OPTIONAL(int, policydb_load_isids, (struct policydb * p, struct sidtab *s),
			(p, s), -ENOSYS)
#endif
NKSU_SYMBOL_FN(int, ebitmap_set_bit, (struct ebitmap * e, unsigned long bit, int value),
	       (e, bit, value))
NKSU_SYMBOL_FN(int, ebitmap_get_bit, (struct ebitmap * e, unsigned long bit), (e, bit))
NKSU_SYMBOL_VOID_FN(ebitmap_destroy, (struct ebitmap * e), (e))
NKSU_SYMBOL_FN(int, ebitmap_cpy, (struct ebitmap * dst, struct ebitmap *src), (dst, src))
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
NKSU_SYMBOL_VOID_FN(avc_ss_reset, (u32 seqno), (seqno))
#else
NKSU_SYMBOL_VOID_FN(avc_ss_reset, (void *avc, u32 seqno), (avc, seqno))
#endif
NKSU_SYMBOL_VOID_FN(selnl_notify_policyload, (u32 seqno), (seqno))
/*
 * selinux_status_update_policyload() kept a struct selinux_state argument
 * until 6.4 dropped it with the other helpers' state argument; the seqno
 * parameter became u32 in 6.6.  Match the running kernel's declaration so the
 * __nocfi wrapper is called with an identical type under CFI.
 */
#if LINUX_VERSION_CODE < KERNEL_VERSION(6, 4, 0)
NKSU_SYMBOL_VOID_FN(selinux_status_update_policyload, (struct selinux_state * state, int seqno),
		    (state, seqno))
NKSU_SYMBOL_VOID_FN(selinux_status_update_setenforce,
		    (struct selinux_state * state, int enforcing), (state, enforcing))
#elif LINUX_VERSION_CODE < KERNEL_VERSION(6, 6, 0)
NKSU_SYMBOL_VOID_FN(selinux_status_update_policyload, (int seqno), (seqno))
NKSU_SYMBOL_VOID_FN(selinux_status_update_setenforce, (int enforcing), (enforcing))
#else
NKSU_SYMBOL_VOID_FN(selinux_status_update_policyload, (u32 seqno), (seqno))
NKSU_SYMBOL_VOID_FN(selinux_status_update_setenforce, (bool enforcing), (enforcing))
#endif
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
NKSU_SYMBOL_FN(int, security_context_to_sid,
	       (const char *scontext, u32 scontext_len, u32 *sid, gfp_t gfp_flags),
	       (scontext, scontext_len, sid, gfp_flags))
NKSU_SYMBOL_FN(int, avc_has_perm,
	       (u32 ssid, u32 tsid, u16 tclass, u32 requested, struct common_audit_data *auditdata),
	       (ssid, tsid, tclass, requested, auditdata))
#else
NKSU_SYMBOL_FN(int, security_context_to_sid,
	       (struct selinux_state * state, const char *scontext, u32 scontext_len, u32 *sid,
		gfp_t gfp_flags),
	       (state, scontext, scontext_len, sid, gfp_flags))
NKSU_SYMBOL_FN(int, security_sid_to_context,
	       (struct selinux_state * state, u32 sid, char **scontext, u32 *scontext_len),
	       (state, sid, scontext, scontext_len))
NKSU_SYMBOL_VOID_FN(security_compute_av_user,
		    (struct selinux_state * state, u32 ssid, u32 tsid, u16 tclass,
		     struct av_decision *avd),
		    (state, ssid, tsid, tclass, avd))
NKSU_SYMBOL_FN(int, avc_has_perm,
	       (struct selinux_state * state, u32 ssid, u32 tsid, u16 tclass, u32 requested,
		struct common_audit_data *auditdata),
	       (state, ssid, tsid, tclass, requested, auditdata))
#endif
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
/*
 * Policy cloning (selinux/policy.c) builds a private sidtab for the working
 * policy so injected types never contaminate the clean policy's SID table.
 * sidtab_search_entry_force is optional: it only matters for policies that
 * contain uninterpreted contexts.
 */
NKSU_SYMBOL_FN(int, sidtab_init, (struct sidtab * s), (s))
NKSU_SYMBOL_FN(int, sidtab_set_initial, (struct sidtab * s, u32 sid, struct context *context),
	       (s, sid, context))
NKSU_SYMBOL_VOID_FN(sidtab_destroy, (struct sidtab * s), (s))
NKSU_SYMBOL_FN(int, sidtab_context_to_sid, (struct sidtab * s, struct context *context, u32 *sid),
	       (s, context, sid))
NKSU_SYMBOL_FN(struct sidtab_entry *, sidtab_search_entry, (struct sidtab * s, u32 sid), (s, sid))
NKSU_SYMBOL_FN_OPTIONAL(struct sidtab_entry *, sidtab_search_entry_force,
			(struct sidtab * s, u32 sid), (s, sid), NULL)
#else
NKSU_SYMBOL_VOID_FN(sidtab_destroy, (struct sidtab * s), (s))
#endif

/*
 * The vendored SELinux policy engine (selinux/engine.c) is used on 6.4+.
 * None of these symbols is exported, and several are reached from header
 * inlines as well as directly, so route every one through the pointer layer.
 */
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
NKSU_SYMBOL_FN(int, mls_compute_context_len, (struct policydb * p, struct context *context),
	       (p, context))
NKSU_SYMBOL_VOID_FN(mls_sid_to_context,
		    (struct policydb * p, struct context *context, char **scontext),
		    (p, context, scontext))
NKSU_SYMBOL_FN(int, mls_context_to_sid,
	       (struct policydb * p, char oldc, char *scontext, struct context *context,
		struct sidtab *s, u32 def_sid),
	       (p, oldc, scontext, context, s, def_sid))
NKSU_SYMBOL_FN(int, policydb_context_isvalid, (struct policydb * p, struct context *c), (p, c))
#if CONFIG_SECURITY_SELINUX_SID2STR_CACHE_SIZE > 0
NKSU_SYMBOL_FN(int, sidtab_sid2str_get,
	       (struct sidtab * s, struct sidtab_entry *entry, char **out, u32 *out_len),
	       (s, entry, out, out_len))
NKSU_SYMBOL_VOID_FN(sidtab_sid2str_put,
		    (struct sidtab * s, struct sidtab_entry *entry, const char *str, u32 str_len),
		    (s, entry, str, str_len))
#endif
NKSU_SYMBOL_FN(int, ebitmap_cmp, (const struct ebitmap *e1, const struct ebitmap *e2), (e1, e2))
NKSU_SYMBOL_FN(int, ebitmap_contains,
	       (const struct ebitmap *e1, const struct ebitmap *e2, u32 last_e2bit),
	       (e1, e2, last_e2bit))
NKSU_SYMBOL_VOID_FN(services_compute_xperms_drivers,
		    (struct extended_perms * xperms, struct avtab_node *node), (xperms, node))
NKSU_SYMBOL_VOID_FN(cond_compute_av,
		    (struct avtab * ctab, struct avtab_key *key, struct av_decision *avd,
		     struct extended_perms *xperms),
		    (ctab, key, avd, xperms))
#endif
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 3, 0)
NKSU_SYMBOL_FN(int, __vfs_setxattr_noperm,
	       (struct mnt_idmap * idmap, struct dentry *dentry, const char *name,
		const void *value, size_t size, int flags),
	       (idmap, dentry, name, value, size, flags))
#elif LINUX_VERSION_CODE >= KERNEL_VERSION(5, 12, 0)
NKSU_SYMBOL_FN(int, __vfs_setxattr_noperm,
	       (struct user_namespace * mnt_userns, struct dentry *dentry, const char *name,
		const void *value, size_t size, int flags),
	       (mnt_userns, dentry, name, value, size, flags))
#else
NKSU_SYMBOL_FN(int, __vfs_setxattr_noperm,
	       (struct dentry * dentry, const char *name, const void *value, size_t size,
		int flags),
	       (dentry, name, value, size, flags))
#endif
NKSU_SYMBOL_VOID_FN(seccomp_filter_release, (struct task_struct * tsk), (tsk))
NKSU_SYMBOL_FN(struct crypto_akcipher *, crypto_alloc_akcipher,
	       (const char *alg_name, u32 type, u32 mask), (alg_name, type, mask))
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 0, 0)
NKSU_SYMBOL_FN(struct fsnotify_group *, fsnotify_alloc_group,
	       (const struct fsnotify_ops *ops, int flags), (ops, flags))
#else
NKSU_SYMBOL_FN(struct fsnotify_group *, fsnotify_alloc_group, (const struct fsnotify_ops *ops),
	       (ops))
#endif
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 9, 0)
NKSU_SYMBOL_VOID_FN(fsnotify_init_mark, (struct fsnotify_mark * mark, struct fsnotify_group *group),
		    (mark, group))
#endif
NKSU_SYMBOL_VOID_FN(fsnotify_put_mark, (struct fsnotify_mark * mark), (mark))
NKSU_SYMBOL_VOID_FN(fsnotify_put_group, (struct fsnotify_group * group), (group))
NKSU_SYMBOL_VOID_FN(fsnotify_destroy_mark,
		    (struct fsnotify_mark * mark, struct fsnotify_group *group), (mark, group))
/*
 * The umount check in manager/manager.c removes /data/adb/ncore just before
 * /data goes away.  The removal is only durable once its filesystem is
 * flushed, and ksys_sync() is not exported, so the check flushes the one
 * superblock that changed.
 */
NKSU_SYMBOL_FN(int, sync_filesystem, (struct super_block * sb), (sb))
/*
 * The umount hook must not leave the verified file open when it returns to
 * the original umount2: the deferred fput task_work would keep the mount busy.
 * __fput_sync() only permits non-kthread callers from 6.6 on; older kernels
 * fall back to fput().
 */
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 6, 0)
NKSU_SYMBOL_VOID_FN(__fput_sync, (struct file * file), (file))
#endif
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 10, 0)
NKSU_SYMBOL_FN(int, fsnotify_add_mark,
	       (struct fsnotify_mark * mark, void *obj, unsigned int obj_type, int add_flags),
	       (mark, obj, obj_type, add_flags))
#elif LINUX_VERSION_CODE >= KERNEL_VERSION(5, 4, 0)
NKSU_SYMBOL_FN(int, fsnotify_add_mark,
	       (struct fsnotify_mark * mark, struct fsnotify_mark_connector **conn,
		unsigned int obj_type, int add_flags, __kernel_fsid_t *fsid),
	       (mark, conn, obj_type, add_flags, fsid))
#else
NKSU_SYMBOL_FN(int, fsnotify_add_mark,
	       (struct fsnotify_mark * mark, struct fsnotify_group *group, struct inode *inode,
		struct vfsmount *mnt, int allow_dups),
	       (mark, group, inode, mnt, allow_dups))
#endif
NKSU_SYMBOL_FN(int, access_process_vm,
	       (struct task_struct * tsk, unsigned long addr, void *buf, size_t len,
		unsigned int gup_flags),
	       (tsk, addr, buf, len, gup_flags))
NKSU_SYMBOL_FN(const char *, btf_name_by_offset, (const struct btf *btf, u32 offset), (btf, offset))
NKSU_SYMBOL_FN(s32, btf_find_by_name_kind, (const struct btf *btf, const char *name, u8 kind),
	       (btf, name, kind))
NKSU_SYMBOL_FN(const struct btf_type *, btf_type_by_id, (const struct btf *btf, u32 type_id),
	       (btf, type_id))
NKSU_SYMBOL_FN(const struct btf_type *, btf_type_skip_modifiers,
	       (const struct btf *btf, u32 id, u32 *res_id), (btf, id, res_id))

/*
 * Symbols some kernels lack.  Their wrappers check the pointer and either
 * return a sentinel or do nothing, so callers never need a raw pointer call.
 */
NKSU_SYMBOL_FN_OPTIONAL(int, register_kprobe, (struct kprobe * p), (p), -ENOENT)
NKSU_SYMBOL_VOID_FN_OPTIONAL(unregister_kprobe, (struct kprobe * p), (p))
NKSU_SYMBOL_FN_OPTIONAL(int, ida_alloc_range,
			(struct ida * ida, unsigned int min, unsigned int max, gfp_t gfp),
			(ida, min, max, gfp), -ENOSYS)
NKSU_SYMBOL_FN_OPTIONAL(int, kallsyms_lookup_size_offset,
			(unsigned long addr, unsigned long *symbolsize, unsigned long *offset),
			(addr, symbolsize, offset), -ENOENT)
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
NKSU_SYMBOL_FN_OPTIONAL(int, security_bounded_transition, (u32 old_sid, u32 new_sid),
			(old_sid, new_sid), -ENOENT)
#else
NKSU_SYMBOL_FN_OPTIONAL(int, security_bounded_transition,
			(struct selinux_state * state, u32 old_sid, u32 new_sid),
			(state, old_sid, new_sid), -ENOENT)
#endif
NKSU_SYMBOL_FN_OPTIONAL(bool, current_is_single_threaded, (void), (), false)
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 4, 0)
void security_dump_masked_av(struct policydb *policydb, struct context *scontext,
			     struct context *tcontext, u16 tclass, u32 permissions,
			     const char *reason);
NKSU_SYMBOL_VOID_FN_OPTIONAL(security_dump_masked_av,
			     (struct policydb * policydb, struct context *scontext,
			      struct context *tcontext, u16 tclass, u32 permissions,
			      const char *reason),
			     (policydb, scontext, tcontext, tclass, permissions, reason))
void context_struct_compute_av(struct policydb *policydb, struct context *scontext,
			       struct context *tcontext, u16 tclass, struct av_decision *avd,
			       struct extended_perms *xperms);
NKSU_SYMBOL_VOID_FN_OPTIONAL(context_struct_compute_av,
			     (struct policydb * policydb, struct context *scontext,
			      struct context *tcontext, u16 tclass, struct av_decision *avd,
			      struct extended_perms *xperms),
			     (policydb, scontext, tcontext, tclass, avd, xperms))
#endif

/* Resolve all symbols into the pointers; returns negative errno if any fail. */
int nksu_symbol_compat_init(void);

/* Clear the pointers (module unload). */
void nksu_symbol_compat_exit(void);

#endif /* NKSU_SYMBOL_COMPAT_DECLS_H */
