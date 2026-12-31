// SPDX-License-Identifier: GPL-3.0-or-later
#include <linux/binfmts.h>
#include <linux/compiler.h>
#include <linux/cred.h>
#include <linux/err.h>
#include <linux/errno.h>
#include <linux/fs.h>
#include <linux/kernel.h>
#include <linux/mm.h>
#include <linux/module.h>
#include <linux/pid.h>
#include <linux/rcupdate.h>
#include <linux/sched.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/trace_events.h>
#include <linux/tracepoint.h>
#include <linux/uaccess.h>
#include <linux/version.h>
#include <linux/stat.h>
#include <asm/ptrace.h>
#include <asm/unistd.h>

#include "hook/hook.h"
#include "hook/syscall.h"
#include "manager/manager.h"
#include "privilege/privilege.h"
#include "selinux/selinux.h"
#include "manager/ioctl.h"
#include "privilege/profile.h"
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
		if (fmac_manager_ctlfd_get() < 0)
			pr_err_ratelimited("cannot attach control fd\n");
		return 1;

	default:
		return 0;
	}
}

/*
 * Redirect /system/bin/su for managed profiles by rewriting the user's path
 * string in place for the duration of the syscall.  The original path is 15
 * bytes including its NUL, while the exec target /data/adb/su is 13 bytes and
 * the stat/access target /system/bin/sh is 15 bytes, so both replacements fit
 * in the caller's existing buffer.  No extra page mapping is needed, avoiding
 * the temporary VMA that would be visible in /proc/<pid>/maps.
 *
 * execve/execveat are rewritten to /data/adb/su; faccessat/faccessat2/
 * newfstatat/statx are rewritten to /system/bin/sh so all stat-like syscalls
 * have the same wrapper overhead.  The original string is restored when the
 * original syscall returns without a successful exec.  If the copy fails, exec
 * fails closed and stat/access run the original path unchanged.
 */
static bool nksu_path_hooks_ready;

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

static void nksu_path_restore(const char __user *upath)
{
	if (unlikely(copy_to_user((char __user *)upath, SU_PATH, SU_PATH_LEN)))
		pr_warn_ratelimited("cannot restore su path (pid %d)\n", current->pid);
}

/*
 * If @upath is /system/bin/su and the caller has a managed profile, overwrite
 * it in place with @replacement for the duration of the syscall.  Returns 1
 * when the buffer was rewritten (the caller must restore it before returning),
 * 0 to run the original syscall unchanged, and a negative errno when exec must
 * fail closed because the replacement could not be written.
 */
static int nksu_path_redirect(const char __user *upath, const char *replacement,
			      size_t replacement_len, bool require_target)
{
	char buf[SU_PATH_LEN];
	ssize_t len;

	if (unlikely(!nksu_profile_has_uid(__kuid_val(task_uid(current)))))
		return 0;
	if (unlikely(!upath || !current->mm || (current->flags & PF_EXITING)))
		return 0;
	if (unlikely(replacement_len > SU_PATH_LEN))
		return require_target ? -EINVAL : 0;

	len = strncpy_from_user(buf, upath, sizeof(buf));
	if (unlikely(len != SU_PATH_LEN - 1) || !path_is_su(buf))
		return 0;

	if (unlikely(copy_to_user((char __user *)upath, replacement, replacement_len))) {
		if (require_target) {
			pr_err_ratelimited("refusing su exec without redirect write (pid %d)\n",
					   current->pid);
			return -EFAULT;
		}
		pr_warn_ratelimited("cannot write su redirect path for stat (pid %d)\n",
				    current->pid);
		return 0;
	}

	return 1;
}

struct nksu_exec_state {
	const char __user *upath;
	struct cred *saved_creds;
	bool switch_ns;
	bool redirected;
};

static int nksu_exec_begin(const char __user *upath, struct nksu_exec_state *st)
{
	int ret;

	ret = nksu_path_redirect(upath, REDIRECT_TARGET, REDIRECT_TARGET_LEN, true);
	if (ret <= 0)
		return ret;

	st->upath = upath;
	st->saved_creds = prepare_creds();
	if (!st->saved_creds) {
		nksu_path_restore(upath);
		return -ENOMEM;
	}
	ret = privilege_escalate_creds_from_profile(NULL, &st->switch_ns);
	if (ret) {
		nksu_path_restore(upath);
		abort_creds(st->saved_creds);
		st->saved_creds = NULL;
		return ret;
	}
	st->redirected = true;
	return 1;
}

static void nksu_exec_end(struct nksu_exec_state *st, long ret)
{
	if (!st->redirected)
		return;
	if (ret) {
		nksu_path_restore(st->upath);
		commit_creds(st->saved_creds);
	} else {
		abort_creds(st->saved_creds);
		privilege_finish_escalation(st->switch_ns);
	}
	st->redirected = false;
}

#ifdef CONFIG_ARCH_HAS_SYSCALL_WRAPPER
static syscall_fn_t nksu_orig_execve_sys;
static syscall_fn_t nksu_orig_execveat_sys;
static syscall_fn_t nksu_orig_faccessat_sys;
static syscall_fn_t nksu_orig_newfstatat_sys;

static long nksu_sys_execve(const struct pt_regs *regs)
{
	struct pt_regs *r = (struct pt_regs *)regs;
	const char __user *upath = (const char __user *)r->regs[0];
	struct nksu_exec_state st = { 0 };
	long ret;
	int prep;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;

	prep = nksu_exec_begin(upath, &st);
	if (prep < 0) {
		module_put(THIS_MODULE);
		return prep;
	}

	ret = nksu_orig_execve_sys(regs);
	nksu_exec_end(&st, ret);
	module_put(THIS_MODULE);
	return ret;
}

static long nksu_sys_execveat(const struct pt_regs *regs)
{
	struct pt_regs *r = (struct pt_regs *)regs;
	const char __user *upath = (const char __user *)r->regs[1];
	struct nksu_exec_state st = { 0 };
	long ret;
	int prep;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;

	prep = nksu_exec_begin(upath, &st);
	if (prep < 0) {
		module_put(THIS_MODULE);
		return prep;
	}

	ret = nksu_orig_execveat_sys(regs);
	nksu_exec_end(&st, ret);
	module_put(THIS_MODULE);
	return ret;
}

static long nksu_sys_path_at(const struct pt_regs *regs, syscall_fn_t orig)
{
	struct pt_regs *r = (struct pt_regs *)regs;
	const char __user *upath = (const char __user *)r->regs[1];
	long ret;
	int prep;

	prep = nksu_path_redirect(upath, SH_PATH, SH_PATH_LEN, false);
	ret = orig(regs);
	if (prep > 0)
		nksu_path_restore(upath);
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
	struct nksu_exec_state st = { 0 };
	long ret;
	int prep;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;

	prep = nksu_exec_begin(filename, &st);
	if (prep < 0) {
		module_put(THIS_MODULE);
		return prep;
	}

	ret = nksu_orig_execve_native(filename, argv, envp);
	nksu_exec_end(&st, ret);
	module_put(THIS_MODULE);
	return ret;
}

static long nksu_sys_execveat_native(int dfd, const char __user *filename,
				     const char __user *const __user *argv,
				     const char __user *const __user *envp, int flags)
{
	struct nksu_exec_state st = { 0 };
	long ret;
	int prep;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;

	prep = nksu_exec_begin(filename, &st);
	if (prep < 0) {
		module_put(THIS_MODULE);
		return prep;
	}

	ret = nksu_orig_execveat_native(dfd, filename, argv, envp, flags);
	nksu_exec_end(&st, ret);
	module_put(THIS_MODULE);
	return ret;
}

static long nksu_sys_faccessat_native(int dfd, const char __user *filename, int mode)
{
	long ret;
	int prep;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;
	prep = nksu_path_redirect(filename, SH_PATH, SH_PATH_LEN, false);
	ret = nksu_orig_faccessat_native(dfd, filename, mode);
	if (prep > 0)
		nksu_path_restore(filename);
	module_put(THIS_MODULE);
	return ret;
}

static long nksu_sys_newfstatat_native(int dfd, const char __user *filename,
				       struct stat __user *statbuf, int flag)
{
	long ret;
	int prep;

	if (!try_module_get(THIS_MODULE))
		return -ENOSYS;
	prep = nksu_path_redirect(filename, SH_PATH, SH_PATH_LEN, false);
	ret = nksu_orig_newfstatat_native(dfd, filename, statbuf, flag);
	if (prep > 0)
		nksu_path_restore(filename);
	module_put(THIS_MODULE);
	return ret;
}
#endif

static int nksu_path_unhook_all(void)
{
	int ret = 0, err;

	if (!nksu_path_hooks_ready)
		return 0;
#define NKSU_UNHOOK_PATH(nr)                                                      \
	do {                                                                      \
		err = syscall_slot_unhook(nr);                                    \
		if (err && err != -ENOENT && !ret)                                \
			ret = err;                                                \
	} while (0)
	NKSU_UNHOOK_PATH(__NR_execve);
	NKSU_UNHOOK_PATH(__NR_execveat);
	NKSU_UNHOOK_PATH(__NR_faccessat);
	NKSU_UNHOOK_PATH(__NR_newfstatat);
#ifdef __NR_statx
	NKSU_UNHOOK_PATH(__NR_statx);
#endif
#ifdef __NR_faccessat2
	NKSU_UNHOOK_PATH(__NR_faccessat2);
#endif
#undef NKSU_UNHOOK_PATH
	if (!ret)
		nksu_path_hooks_ready = false;
	return ret;
}

int nksu_path_init(void)
{
	int ret;

	if (REDIRECT_TARGET_LEN > SU_PATH_LEN || SH_PATH_LEN > SU_PATH_LEN) {
		pr_err("su redirect paths do not fit the syscall buffer\n");
		return -EINVAL;
	}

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

	pr_info("su redirect paths rewritten in place\n");
	return 0;

err_path:
	if (nksu_path_unhook_all())
		pr_err("su path hook rollback incomplete\n");
	return ret;
}

void nksu_path_exit(void)
{
	if (nksu_path_unhook_all())
		pr_err("su path hooks left installed\n");
}

/*
 * Root from an authorized app thread, without spawning `su`.
 *
 * An authorized app may ask the kernel for root directly from its own
 * threads.  Only setresuid() is usable for that: Android's app seccomp policy
 * allows setresuid(2) but kills the process with SIGSYS on setuid(2) /
 * setreuid(2), and all callers go through setresuid (see the Kotlin root file
 * reader in manager/app/src/main/kotlin/me/aqnya/nekosu/neko/NekoRootFile.kt).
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
		tracepoint_synchronize_unregister();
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
