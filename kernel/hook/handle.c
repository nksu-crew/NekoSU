// SPDX-License-Identifier: GPL-3.0-or-later
#include <linux/binfmts.h>
#include <linux/compiler.h>
#include <linux/cred.h>
#include <linux/err.h>
#include <linux/errno.h>
#include <linux/fs.h>
#include <linux/kernel.h>
#include <linux/mman.h>
#include <linux/mm.h>
#include <linux/module.h>
#include <linux/pid.h>
#include <linux/rcupdate.h>
#include <linux/sched.h>
#include <linux/shmem_fs.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/trace_events.h>
#include <linux/tracepoint.h>
#include <linux/uaccess.h>
#include <linux/version.h>
#include <linux/stat.h>
#include <asm/barrier.h>
#include <asm/ptrace.h>
#include <asm/unistd.h>

#include "hook/hook.h"
#include "hook/syscall.h"
#include "manager/manager.h"
#include "privilege/privilege.h"
#include "selinux/selinux.h"
#include "manager/ioctl.h"
#include <fmac.h>
#include "klog.h"
#include "lib/symbol/symbol.h"

/* Last: redirects unexported symbols through resolved pointers. */
#include "lib/symbol/symbol_compat.h"

long handle_prctl_hooks(struct pt_regs *regs)
{
#if defined(__aarch64__)
	unsigned long option = regs->regs[0];
#elif defined(__x86_64__)
	unsigned long option = regs->di;
#endif

	if (likely(!is_manager())) {
		return 0;
	}

	switch (option) {
	case NKSU_PRCTL_GET_CTL_FD:
		if (fmac_ctlfd_get() < 0)
			pr_err_ratelimited("cannot attach control fd\n");
		return 1;

	default:
		return 0;
	}
}

/*
 * The su redirect path strings (the standalone su executable for exec,
 * /system/bin/sh for stat/access) live in one private shmem page, created at boot.
 *
 * They are mapped into the caller only for the syscall that needs them:
 * execve/execveat of /system/bin/su and faccessat/faccessat2/newfstatat/statx
 * of su.  The stat-like syscalls are all hooked together so a timing
 * comparison between e.g. fstatat and statx sees the same wrapper overhead.
 * A persistent mapping in every zygote and app process would itself show up
 * in /proc/<pid>/maps and reveal the module, so the page is mapped right
 * before the original syscall runs and unmapped on failure; a successful exec
 * replaces the mm and drops it anyway.
 *
 * The inode is created by shmem_kernel_file_setup(), which marks it S_PRIVATE
 * so SELinux does not perform inode-level FILE__MAP checks against the target
 * process's domain.  FMODE_WRITE is cleared before the first mapping, so the
 * mapping is shared and read-only and the process cannot replace the target
 * path (a writable or private mapping would allow a racing thread to redirect
 * the privileged exec to an arbitrary binary).
 */
#define NKSU_PATH_EXEC_OFF 0UL
#define NKSU_PATH_SH_OFF 64UL

static struct file *nksu_path_file;
static bool nksu_path_ready;
static bool nksu_path_hooks_ready;
static typeof(shmem_kernel_file_setup) *nksu_shmem_kernel_file_setup;

static struct tracepoint *nksu_find_tracepoint(const char *name);

struct nksu_tp_find_ctx {
	const char *name;
	struct tracepoint **out;
};

static void nksu_tp_find_cb(struct tracepoint *tp, void *priv)
{
	struct nksu_tp_find_ctx *ctx = priv;

	if (*ctx->out)
		return;
	if (strcmp(tp->name, ctx->name) == 0)
		*ctx->out = tp;
}

static struct tracepoint *nksu_find_tracepoint(const char *name)
{
	struct tracepoint *result = NULL;
	struct nksu_tp_find_ctx ctx = { .name = name, .out = &result };

	for_each_kernel_tracepoint(nksu_tp_find_cb, &ctx);
	return result;
}

/*
 * Map the staged page read-only into the current process.  The inode is
 * S_PRIVATE, so SELinux skips the inode permission checks, but file_has_perm()
 * still rejects an FD__USE transition from the target process's SID to the
 * SID that created the file; map under the file's own cred.
 */
static int nksu_path_map_temp(unsigned long *addr_out)
{
	const struct cred *old;
	struct file *file;
	unsigned long addr;

	*addr_out = 0;
	if (unlikely(!smp_load_acquire(&nksu_path_ready)))
		return -ESHUTDOWN;
	if (unlikely(!current->mm || (current->flags & PF_EXITING)))
		return -ESRCH;
	file = READ_ONCE(nksu_path_file);
	if (unlikely(!file))
		return -ESHUTDOWN;
	if (unlikely(!file->f_cred))
		return -EINVAL;

	old = override_creds(file->f_cred);
	addr = vm_mmap(file, 0, PAGE_SIZE, PROT_READ, MAP_SHARED, 0);
	revert_creds(old);
	if (IS_ERR_VALUE(addr))
		return (int)addr;
	*addr_out = addr;
	return 0;
}

static void nksu_path_unmap_temp(unsigned long addr)
{
	if (addr)
		vm_munmap(addr, PAGE_SIZE);
}

/*
 * If @upath is /system/bin/su and the caller has a managed profile, map the
 * standalone su redirect page and return the user address of the replacement
 * string. Returns 1 when *new_uaddr is set, 0 to run the original syscall
 * unchanged, and a negative errno when exec cannot safely redirect.
 */
static int nksu_path_redirect(const char __user *upath, size_t target_off, bool require_target,
			      unsigned long *new_uaddr, unsigned long *map_addr)
{
	char buf[SU_PATH_LEN];
	unsigned long base;
	ssize_t len;
	int ret;

	*new_uaddr = 0;
	*map_addr = 0;

	if (unlikely(!nksu_profile_has_uid(__kuid_val(task_uid(current)))))
		return 0;
	if (unlikely(!upath || !current->mm))
		return 0;

	len = strncpy_from_user(buf, upath, sizeof(buf));
	if (unlikely(len != SU_PATH_LEN - 1) || !path_is_su(buf))
		return 0;

	if (unlikely(target_off >= PAGE_SIZE))
		return 0;

	ret = nksu_path_map_temp(&base);
	if (ret) {
		if (require_target) {
			pr_err_ratelimited("refusing su exec without redirect mapping (pid %d): %d\n",
					   current->pid, ret);
			return -EFAULT;
		}
		pr_warn_ratelimited("cannot map su redirect page for stat (pid %d): %d\n",
				    current->pid, ret);
		return 0;
	}
	*map_addr = base;
	*new_uaddr = base + target_off;
	return 1;
}

#ifdef CONFIG_ARCH_HAS_SYSCALL_WRAPPER
static syscall_fn_t nksu_orig_execve_sys;
static syscall_fn_t nksu_orig_execveat_sys;
static syscall_fn_t nksu_orig_faccessat_sys;
static syscall_fn_t nksu_orig_newfstatat_sys;

static long nksu_sys_execve(const struct pt_regs *regs)
{
	struct pt_regs *r = (struct pt_regs *)regs;
	unsigned long new_uaddr, map_addr;
	long ret;
	int prep;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;

	prep = nksu_path_redirect((const char __user *)r->regs[0], NKSU_PATH_EXEC_OFF, true,
				  &new_uaddr, &map_addr);
	if (prep < 0) {
		module_put(THIS_MODULE);
		return prep;
	}
	if (prep > 0) {
		r->regs[0] = new_uaddr;
		privilege_escalate_from_profile(NULL);
	}

	ret = nksu_orig_execve_sys(regs);
	if (ret)
		nksu_path_unmap_temp(map_addr);
	module_put(THIS_MODULE);
	return ret;
}

static long nksu_sys_execveat(const struct pt_regs *regs)
{
	struct pt_regs *r = (struct pt_regs *)regs;
	unsigned long new_uaddr, map_addr;
	long ret;
	int prep;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;

	prep = nksu_path_redirect((const char __user *)r->regs[1], NKSU_PATH_EXEC_OFF, true,
				  &new_uaddr, &map_addr);
	if (prep < 0) {
		module_put(THIS_MODULE);
		return prep;
	}
	if (prep > 0) {
		r->regs[1] = new_uaddr;
		privilege_escalate_from_profile(NULL);
	}

	ret = nksu_orig_execveat_sys(regs);
	if (ret)
		nksu_path_unmap_temp(map_addr);
	module_put(THIS_MODULE);
	return ret;
}

static long nksu_sys_path_at(const struct pt_regs *regs, syscall_fn_t orig)
{
	struct pt_regs *r = (struct pt_regs *)regs;
	unsigned long new_uaddr, map_addr;
	long ret;

	ret = nksu_path_redirect((const char __user *)r->regs[1], NKSU_PATH_SH_OFF, false,
				 &new_uaddr, &map_addr);
	if (ret > 0)
		r->regs[1] = new_uaddr;

	ret = orig(regs);
	nksu_path_unmap_temp(map_addr);
	return ret;
}

static long nksu_sys_faccessat(const struct pt_regs *regs)
{
	long ret;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;
	ret = nksu_sys_path_at(regs, nksu_orig_faccessat_sys);
	module_put(THIS_MODULE);
	return ret;
}

static long nksu_sys_newfstatat(const struct pt_regs *regs)
{
	long ret;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;
	ret = nksu_sys_path_at(regs, nksu_orig_newfstatat_sys);
	module_put(THIS_MODULE);
	return ret;
}

#ifdef __NR_statx
static syscall_fn_t nksu_orig_statx_sys;

static long nksu_sys_statx(const struct pt_regs *regs)
{
	long ret;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;
	ret = nksu_sys_path_at(regs, nksu_orig_statx_sys);
	module_put(THIS_MODULE);
	return ret;
}
#endif

#ifdef __NR_faccessat2
static syscall_fn_t nksu_orig_faccessat2_sys;

static long nksu_sys_faccessat2(const struct pt_regs *regs)
{
	long ret;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;
	ret = nksu_sys_path_at(regs, nksu_orig_faccessat2_sys);
	module_put(THIS_MODULE);
	return ret;
}
#endif
#else
static long (*nksu_orig_execve_native)(const char __user *filename,
				       const char __user *const __user *argv,
				       const char __user *const __user *envp);
static long (*nksu_orig_execveat_native)(int dfd, const char __user *filename,
					 const char __user *const __user *argv,
					 const char __user *const __user *envp, int flags);
static long (*nksu_orig_faccessat_native)(int dfd, const char __user *filename, int mode);
static long (*nksu_orig_newfstatat_native)(int dfd, const char __user *filename,
					   struct stat __user *statbuf, int flag);

static long nksu_sys_execve_native(const char __user *filename,
				   const char __user *const __user *argv,
				   const char __user *const __user *envp)
{
	unsigned long new_uaddr, map_addr;
	long ret;
	int prep;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;

	prep = nksu_path_redirect(filename, NKSU_PATH_EXEC_OFF, true, &new_uaddr, &map_addr);
	if (prep < 0) {
		module_put(THIS_MODULE);
		return prep;
	}
	if (prep > 0) {
		filename = (const char __user *)new_uaddr;
		privilege_escalate_from_profile(NULL);
	}

	ret = nksu_orig_execve_native(filename, argv, envp);
	if (ret)
		nksu_path_unmap_temp(map_addr);
	module_put(THIS_MODULE);
	return ret;
}

static long nksu_sys_execveat_native(int dfd, const char __user *filename,
				     const char __user *const __user *argv,
				     const char __user *const __user *envp, int flags)
{
	unsigned long new_uaddr, map_addr;
	long ret;
	int prep;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;

	prep = nksu_path_redirect(filename, NKSU_PATH_EXEC_OFF, true, &new_uaddr, &map_addr);
	if (prep < 0) {
		module_put(THIS_MODULE);
		return prep;
	}
	if (prep > 0) {
		filename = (const char __user *)new_uaddr;
		privilege_escalate_from_profile(NULL);
	}

	ret = nksu_orig_execveat_native(dfd, filename, argv, envp, flags);
	if (ret)
		nksu_path_unmap_temp(map_addr);
	module_put(THIS_MODULE);
	return ret;
}

static long nksu_sys_faccessat_native(int dfd, const char __user *filename, int mode)
{
	unsigned long new_uaddr, map_addr;
	long ret;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;
	ret = nksu_path_redirect(filename, NKSU_PATH_SH_OFF, false, &new_uaddr, &map_addr);
	if (ret > 0)
		filename = (const char __user *)new_uaddr;
	ret = nksu_orig_faccessat_native(dfd, filename, mode);
	nksu_path_unmap_temp(map_addr);
	module_put(THIS_MODULE);
	return ret;
}

static long nksu_sys_newfstatat_native(int dfd, const char __user *filename,
				       struct stat __user *statbuf, int flag)
{
	unsigned long new_uaddr, map_addr;
	long ret;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;
	ret = nksu_path_redirect(filename, NKSU_PATH_SH_OFF, false, &new_uaddr, &map_addr);
	if (ret > 0)
		filename = (const char __user *)new_uaddr;
	ret = nksu_orig_newfstatat_native(dfd, filename, statbuf, flag);
	nksu_path_unmap_temp(map_addr);
	module_put(THIS_MODULE);
	return ret;
}
#endif

static void nksu_path_unhook_all(void)
{
	if (!nksu_path_hooks_ready)
		return;
	nksu_path_hooks_ready = false;
	syscall_slot_unhook(__NR_execve);
	syscall_slot_unhook(__NR_execveat);
	syscall_slot_unhook(__NR_faccessat);
	syscall_slot_unhook(__NR_newfstatat);
#ifdef __NR_statx
	syscall_slot_unhook(__NR_statx);
#endif
#ifdef __NR_faccessat2
	syscall_slot_unhook(__NR_faccessat2);
#endif
}

int __nocfi nksu_path_init(void)
{
	char *page;
	struct file *file;
	loff_t pos = 0;
	ssize_t written;
	int ret;

	if (REDIRECT_TARGET_LEN > NKSU_PATH_SH_OFF || NKSU_PATH_SH_OFF + SH_PATH_LEN > PAGE_SIZE) {
		pr_err("redirect paths do not fit the staging page\n");
		return -EINVAL;
	}

	nksu_shmem_kernel_file_setup =
		(typeof(nksu_shmem_kernel_file_setup))NKSU_KSYM_LOOKUP("shmem_kernel_file_setup");
	if (unlikely(!nksu_shmem_kernel_file_setup)) {
		pr_err("unresolved shmem_kernel_file_setup\n");
		return -ENOENT;
	}

	page = kzalloc(PAGE_SIZE, GFP_KERNEL);
	if (!page)
		return -ENOMEM;
	memcpy(page + NKSU_PATH_EXEC_OFF, REDIRECT_TARGET, REDIRECT_TARGET_LEN);
	memcpy(page + NKSU_PATH_SH_OFF, SH_PATH, SH_PATH_LEN);

	file = nksu_shmem_kernel_file_setup("memfd:sh", PAGE_SIZE, 0);
	if (IS_ERR(file)) {
		ret = PTR_ERR(file);
		kfree(page);
		return ret;
	}

	written = nksu_kwrite(file, page, PAGE_SIZE, &pos);
	kfree(page);
	if (written != (ssize_t)PAGE_SIZE) {
		pr_err("cannot stage redirect page: %zd\n", written);
		fput(file);
		return written < 0 ? (int)written : -EIO;
	}

	/*
	 * Drop write access before the first mapping.  mmap_region consults
	 * f_mode when it builds the VMA flags, so this keeps the page shared,
	 * read-only and immune to mprotect(PROT_WRITE).
	 */
	file->f_mode &= ~FMODE_WRITE;
	WRITE_ONCE(nksu_path_file, file);
	smp_store_release(&nksu_path_ready, true);

#ifdef CONFIG_ARCH_HAS_SYSCALL_WRAPPER
	ret = syscall_slot_hook(__NR_execve, nksu_sys_execve, &nksu_orig_execve_sys,
				"nksu_execve");
	if (ret)
		goto err_path;
	nksu_path_hooks_ready = true;
	ret = syscall_slot_hook(__NR_execveat, nksu_sys_execveat, &nksu_orig_execveat_sys,
				"nksu_execveat");
	if (ret)
		goto err_path;
	ret = syscall_slot_hook(__NR_faccessat, nksu_sys_faccessat, &nksu_orig_faccessat_sys,
				"nksu_faccessat");
	if (ret)
		goto err_path;
	ret = syscall_slot_hook(__NR_newfstatat, nksu_sys_newfstatat,
				&nksu_orig_newfstatat_sys, "nksu_newfstatat");
	if (ret)
		goto err_path;
#ifdef __NR_statx
	ret = syscall_slot_hook(__NR_statx, nksu_sys_statx, &nksu_orig_statx_sys,
				"nksu_statx");
	if (ret)
		goto err_path;
#endif
#ifdef __NR_faccessat2
	ret = syscall_slot_hook(__NR_faccessat2, nksu_sys_faccessat2,
				&nksu_orig_faccessat2_sys, "nksu_faccessat2");
	if (ret)
		goto err_path;
#endif
#else
	ret = syscall_slot_hook_native(__NR_execve, (void *)nksu_sys_execve_native,
				       (void **)&nksu_orig_execve_native, "nksu_execve");
	if (ret)
		goto err_path;
	nksu_path_hooks_ready = true;
	ret = syscall_slot_hook_native(__NR_execveat, (void *)nksu_sys_execveat_native,
				       (void **)&nksu_orig_execveat_native, "nksu_execveat");
	if (ret)
		goto err_path;
	ret = syscall_slot_hook_native(__NR_faccessat, (void *)nksu_sys_faccessat_native,
				       (void **)&nksu_orig_faccessat_native, "nksu_faccessat");
	if (ret)
		goto err_path;
	ret = syscall_slot_hook_native(__NR_newfstatat, (void *)nksu_sys_newfstatat_native,
				       (void **)&nksu_orig_newfstatat_native, "nksu_newfstatat");
	if (ret)
		goto err_path;
#endif

	pr_info("staged su redirect paths (mapped on demand)\n");
	return 0;

err_path:
	nksu_path_unhook_all();
	smp_store_release(&nksu_path_ready, false);
	WRITE_ONCE(nksu_path_file, NULL);
	fput(file);
	return ret;
}

void nksu_path_exit(void)
{
	struct file *file;

	smp_store_release(&nksu_path_ready, false);
	nksu_path_unhook_all();

	file = READ_ONCE(nksu_path_file);
	WRITE_ONCE(nksu_path_file, NULL);
	if (file)
		fput(file);
}

/*
 * Root from native code, without spawning `su`.
 *
 * An authorized app may ask the kernel for root directly from native
 * code.  Only setresuid() is usable for that: Android's app seccomp policy
 * allows setresuid(2) but kills the process with SIGSYS on setuid(2) /
 * setreuid(2), and all callers go through setresuid (see the JNI readFile
 * bridge in manager/app/src/main/cpp/neko_jni.cpp).
 *
 * When the call targets root, escalate from the profile just before the real
 * syscall runs; the caller is root by then, so the original call succeeds
 * instead of failing with EPERM.
 *
 * Unauthorized processes never reach here: the dispatcher gates on a
 * managed UID (see probe_sys_enter), and
 * privilege_escalate_from_profile() re-checks the profile before touching
 * credentials.  This mirrors exactly what the su path already grants.
 */
long hook__NR_setresuid(struct pt_regs *regs)
{
	uid_t root_uid;

	/* setresuid(ruid, euid, suid): only euid == 0 actually grants privilege. */
	if (regs->regs[1] != 0)
		return 0;

	if (privilege_escalate_from_profile(&root_uid) == 0) {
		/*
         * The profile decides the resulting uid.  Point the real syscall at
         * that uid as well; otherwise a profile whose root uid is non-zero
         * would be undone the moment the original setresuid(..., 0, ...) runs
         * (the raised capabilities would let it succeed).
         */
		regs->regs[0] = root_uid;
		regs->regs[1] = root_uid;
		regs->regs[2] = root_uid;
	}
	return 0;
}

/*
 * Single source of truth for the syscalls we intercept.  The tracepoint
 * dispatcher (probe_sys_enter) expands it into a switch.
 */
#define NKSU_SYSCALL_HANDLERS(X)          \
	X(__NR_prctl, handle_prctl_hooks) \
	X(__NR_setresuid, hook__NR_setresuid)

static struct tracepoint *tp_sys_enter;
static struct tracepoint *tp_sched_fork;

/* sys_enter callback: filter by managed UID, then dispatch.  The cases come
 * from NKSU_SYSCALL_HANDLERS, so the compiler still emits a decision tree /
 * jump table with no loop or array load on this per-syscall path. */
static void probe_sys_enter(void *data, struct pt_regs *regs, long id)
{
#define NKSU_HOOK_CASE(nr, fn) \
	case nr:               \
		fn(regs);      \
		return;

	if (!nksu_profile_has_uid(__kuid_val(task_uid(current))))
		return;

	switch (id) {
		NKSU_SYSCALL_HANDLERS(NKSU_HOOK_CASE)
	}

#undef NKSU_HOOK_CASE
}

/*
 * Android may start an app from a pre-forked USAP worker, and the tracepoint
 * flag can be cleared by another tracing user.  Do not rely solely on the
 * parent's current flag: zygote/USAP children must stay traceable even if the
 * pool worker lost it before specializing into the manager UID.
 */
static bool nksu_app_process(const struct task_struct *task)
{
	const char *comm = task->comm;

	return !strncmp(comm, "zygote", 6) || !strncmp(comm, "usap", 4) ||
	       strstr(comm, "app_process");
}

/* fork callback: propagate tracing to managed children and to every child of
 * zygote/USAP.  This is O(1) instead of scanning every thread on every fork. */
static void probe_sched_fork(void *data, struct task_struct *parent, struct task_struct *child)
{
	if (!test_tsk_thread_flag(parent, TIF_SYSCALL_TRACEPOINT) && !nksu_app_process(parent) &&
	    !nksu_profile_has_uid(__kuid_val(task_uid(child))))
		return;
	set_tsk_thread_flag(child, TIF_SYSCALL_TRACEPOINT);
}

int load_tracepoint_hook(void)
{
	int ret;

	tp_sys_enter = nksu_find_tracepoint("sys_enter");
	if (!tp_sys_enter) {
		pr_err("cannot find sys_enter tracepoint\n");
		return -ENOENT;
	}

	tp_sched_fork = nksu_find_tracepoint("sched_process_fork");
	if (!tp_sched_fork) {
		pr_err("cannot find sched_process_fork tracepoint\n");
		return -ENOENT;
	}

	ret = tracepoint_probe_register(tp_sys_enter, probe_sys_enter, NULL);
	if (ret) {
		pr_err("register sys_enter probe failed: %d\n", ret);
		return ret;
	}

	ret = tracepoint_probe_register(tp_sched_fork, probe_sched_fork, NULL);
	if (ret) {
		pr_err("register sched_process_fork probe failed: %d\n", ret);
		tracepoint_probe_unregister(tp_sys_enter, probe_sys_enter, NULL);
		return ret;
	}

	pr_info("tracepoint hooks loaded\n");
	return 0;
}

void unload_tracepoint_hook(void)
{
	if (tp_sys_enter)
		tracepoint_probe_unregister(tp_sys_enter, probe_sys_enter, NULL);
	if (tp_sched_fork)
		tracepoint_probe_unregister(tp_sched_fork, probe_sched_fork, NULL);

	tracepoint_synchronize_unregister();

	pr_info("tracepoint hooks unloaded\n");
}
