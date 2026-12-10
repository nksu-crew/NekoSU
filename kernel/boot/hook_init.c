// SPDX-License-Identifier: GPL-3.0-or-later
#include <linux/kthread.h>
#include <linux/wait.h>
#include <linux/delay.h>
#include <linux/completion.h>
#include <linux/cred.h>
#include <linux/string.h>
#include <linux/binfmts.h>
#include <linux/fs.h>
#include <linux/dcache.h>
#include <linux/fcntl.h>
#include <linux/file.h>
#include <linux/fdtable.h>
#include <linux/mm.h>
#include <linux/sched.h>
#include <linux/kconfig.h>
#include <linux/kprobes.h>
#include <asm/processor.h> /* task_pt_regs() */
#include "hook/syscall.h"
#include "hook/dispatch.h"
#include "hook/hook.h"
#include "hook/tools.h"
#include "selinux/selinux.h"
#include "symbol/symbol.h"
#include "nksu.h"
#include "boot/init_rc.h"
#include "component.h"
#include "guards.h"
#include "utils.h"
#include "klog.h"

/* Last: redirects filp_open/kernel_read/kernel_write and friends. */
#include "symbol/symbol_compat.h"

/*
 * How the first-stage exec watcher observes init/zygote.
 *
 * The watcher must be live from the first-stage (vendor_boot) load, before any
 * managed thread or TIF_SYSCALL_TRACEPOINT flag exists, so it cannot use
 * handle.c's sys_enter tracepoint.  It kprobes the exec syscall entry:
 *
 *   - the per-arch syscall wrapper (__arm64_sys_execve & friends) when the
 *     kernel has one.  It receives the syscall pt_regs as its only argument.
 *   - otherwise sys_execve itself.  Whether its registers are already the
 *     syscall arguments or hold that pt_regs pointer is decided per call in
 *     nksu_exec_regs(), not from LINUX_VERSION_CODE: the entry convention
 *     differs across releases that share a version range, and getting it
 *     wrong would silently disable stage detection on a whole kernel.
 *
 * Neither path touches sys_call_table, so nothing depends on a kernel's table
 * layout, and neither needs a per-task flag, so the watcher is live from the
 * first stage.  Kprobes are mandatory: a kernel without them fails the load
 * rather than silently losing boot-stage tracking.
 */

enum init_boot_stage {
	INIT_FIRST_STAGE,
	INIT_SELINUX_SETUP,
	INIT_SECOND_STAGE,
	INIT_STAGE_UNKNOWN,
};

int boot_stage = INIT_FIRST_STAGE;
/* selinux_setup filename redirect is one shot; see watch_exec(). */
static bool preinit_redirected;

/*
 * The wrapper is staged from the running executable while the ramdisk root is
 * still visible, then executed through a shmem fd at selinux_setup.  A regular
 * file cannot be used: writing it from the kernel leaves the write reference in
 * task_work, so the immediate exec fails with ETXTBSY.
 */
static char *nksu_wrapper_data;
static size_t nksu_wrapper_len;
/*
 * The staged wrapper, written once into an anonymous shmem file at init time so
 * the selinux_setup redirect can hand init a /proc/self/fd/N path without doing
 * any sleeping setup from the kprobe pre_handler.
 */
static struct file *nksu_wrapper_file;
// vendor ko load on first_stage, see line 446 on https://android.googlesource.com/platform/system/core/+/refs/heads/main/init/first_stage_init.cpp

/*
 * First-stage (vendor_boot) load: the module probes at init time, long
 * before SELinux policy, /data and the zygote exist.  A temporary exec
 * watcher follows init through its boot stages and brings the real
 * components up at the right moment:
 *
 *   execve(id, "selinux_setup")  -> logged; the policy is loaded next
 *   execve(id, "second_stage")   -> SELinux Hook (domain + rules); the
 *                                   init.rc proxy is installed from the
 *                                   first init.rc read (see kernel/boot/init_rc.c)
 *   execve(app_process -Xzygote) -> feature components (profile, tracepoint,
 *                                   ncore bootstrap...).  Module loading is not
 *                                   started here: it is driven entirely by
 *                                   the injected init.rc, which execs the
 *                                   userspace loader at post-fs-data and
 *                                   late_start.  Then drop the watcher: it
 *                                   exits on its own once the last stage is
 *                                   handled (see stop_init_thread() for the
 *                                   early-exit path at module unload).
 *
 * Zygote ordering: Android init triggers `post-fs-data` *before*
 * `zygote-start` (both from `late-init` in the AOSP init.rc), and this device
 * follows that order, so /data is always mounted by the time zygote runs.
 * That is why the feature components (which need /data) are brought up on
 * zygote detection here, and not at second_stage, which runs before vold
 * mounts and decrypts /data.
 *
 * Late load just initializes everything at once (see core.c).
 */

static struct task_struct *init_thread;
static DECLARE_WAIT_QUEUE_HEAD(stage_wq);
static DECLARE_COMPLETION(init_done);
static bool stage_pending;
static bool init_exiting;
static bool zygote_seen;

static void notify_stage(void)
{
	if (init_thread) {
		WRITE_ONCE(stage_pending, true);
		wake_up_interruptible(&stage_wq);
	}
}

/* argv[1] of the current execve/execveat; returns length or < 0. */
static int read_argv1(struct pt_regs *regs, unsigned int argv_argno, char *buf, size_t len)
{
	return get_argvx_nofault(regs, argv_argno, 1, buf, len);
}

/*
 * Boot-stage exec targets, matched on the exec *path* before any argv is
 * read:
 *   - init (pid 1) re-execs itself (execve, not execveat) to advance its own
 *     stages; pid 1 is handled directly, so it needs no path filter;
 *   - the first zygote is /system/bin/app_process{,32,64} with "-Xzygote".
 *
 * Reading argv is the expensive part (a get_user for the pointer plus a
 * strncpy_from_user of up to MAX_ARG_LEN), and it would otherwise run for
 * every process until zygote appears.  Matching the path first -- a single
 * bounded copy of at most 32 bytes -- keeps that cost to the two exec
 * programs that can actually matter.
 */
#define NKSU_APP_PROCESS_PATH "/system/bin/app_process"
#define NKSU_EXEC_PATH_MAX 32

/* "/system/bin/app_process" with an optional 32/64 ABI suffix. */
static bool exec_path_is_app_process(const char *path, int n)
{
	const size_t base = sizeof(NKSU_APP_PROCESS_PATH) - 1;

	if (unlikely(n < (int)base))
		return false;
	if (memcmp(path, NKSU_APP_PROCESS_PATH, base) != 0)
		return false;

	return path[base] == '\0' || strcmp(path + base, "32") == 0 ||
	       strcmp(path + base, "64") == 0;
}

static bool is_init_path(const char __user *filename)
{
	char path[sizeof("/system/bin/init")];

	if (!filename)
		return false;

	/* Runs from the kprobe pre_handler: must not fault a user page. */
	if (nksu_strncpy_from_user_nofault(path, filename, sizeof(path)) < 0)
		return false;

	return !strcmp(path, "/system/bin/init");
}

/* Stage the running wrapper in memory while /init is still visible. */
static void nksu_stage_wrapper(void)
{
	struct file *in __free(nksu_filp) = NULL;
	void *buf;
	loff_t pos = 0;
	size_t size;
	ssize_t n;

	if (nksu_wrapper_data)
		return;

	if (current->mm && current->mm->exe_file) {
		in = get_file(current->mm->exe_file);
	} else {
		in = filp_open("/init", O_RDONLY, 0);
		if (!IS_ERR_OR_NULL(in) && d_is_symlink(in->f_path.dentry)) {
			pr_info("perinit: /init is a symlink, wrapper not installed\n");
			return;
		}
	}

	if (IS_ERR_OR_NULL(in)) {
		pr_warn("perinit: cannot open the wrapper: %ld\n", PTR_ERR(in));
		return;
	}
	if (!S_ISREG(file_inode(in)->i_mode)) {
		pr_warn("perinit: wrapper is not a regular file\n");
		return;
	}

	size = (size_t)i_size_read(file_inode(in));
	if (size < 4 || size > 8 * 1024 * 1024)
		return;

	buf = kvmalloc(size, GFP_KERNEL);
	if (!buf) {
		pr_err("perinit: cannot allocate %zu bytes for the wrapper\n", size);
		return;
	}

	n = nksu_kread(in, buf, size, &pos);
	if (n <= 0 || (size_t)n < 4 ||
	    memcmp(buf,
		   "\x7f"
		   "ELF",
		   4)) {
		pr_err("perinit: wrapper is not a valid ELF (%zd bytes)\n", n);
		kvfree(buf);
		return;
	}

	nksu_wrapper_data = buf;
	nksu_wrapper_len = (size_t)n;
	pr_info("perinit: wrapper staged in memory (%zd bytes)\n", n);
}

/*
 * Freeze the staged wrapper into an anonymous shmem file once, at init time.
 *
 * The selinux_setup redirect runs inside a kprobe pre_handler, which is atomic
 * and may not sleep, while shmem_file_setup()/kernel_write() both can.  Doing
 * them here (process context, before the watcher is armed) leaves the redirect
 * with only an fd_install() and a pointer swap.
 */
static int nksu_stage_wrapper_shmem(void)
{
	struct file *file;
	loff_t pos = 0;
	ssize_t n;

	if (nksu_wrapper_file)
		return 0;
	if (!nksu_wrapper_data) {
		pr_warn("perinit: no wrapper staged, perinit redirect disabled\n");
		return -ENOENT;
	}

	file = shmem_file_setup("[nksu_init]", nksu_wrapper_len, 0);
	if (IS_ERR(file)) {
		pr_err("perinit: shmem_file_setup failed: %ld\n", PTR_ERR(file));
		return (int)PTR_ERR(file);
	}
	if (!file)
		return -ENOMEM;

	n = nksu_kwrite(file, nksu_wrapper_data, nksu_wrapper_len, &pos);
	if (n != (ssize_t)nksu_wrapper_len) {
		pr_err("perinit: write shmem wrapper failed: %zd/%zu\n", n,
		       nksu_wrapper_len);
		fput(file);
		return -EIO;
	}

	/* The shmem file owns the image now. */
	nksu_wrapper_file = file;
	kvfree(nksu_wrapper_data);
	nksu_wrapper_data = NULL;
	nksu_wrapper_len = 0;
	pr_info("perinit: wrapper staged in shmem\n");
	return 0;
}

/*
 * Point init's selinux_setup exec at the staged wrapper.
 *
 * init passes a string literal to execv(), so the original pointer resolves to
 * read-only memory and cannot be rewritten in place.  Stage /proc/self/fd/N on
 * the user stack (nofault: this runs in atomic kprobe context) and hand that
 * back as the filename argument.  On any failure leave init's original
 * filename untouched so it execs its normal target instead of dying.
 */
static bool redirect_init_path(struct pt_regs *regs, unsigned int argno)
{
	const char __user *filename = (const char __user *)get_syscall_arg(regs, argno);
	char fd_path[32];
	char __user *replacement;
	struct file *file = nksu_wrapper_file;
	int fd, len;

	if (!is_init_path(filename))
		return false;

	if (!file) {
		pr_warn("perinit: no staged wrapper, not redirecting\n");
		return false;
	}

	/*
	 * init has free low descriptors, so get_unused_fd_flags() takes the
	 * bitmap fast path and neither allocates nor expands the fdtable -- no
	 * sleeping allocation here despite the atomic kprobe context.
	 */
	fd = get_unused_fd_flags(O_CLOEXEC);
	if (fd < 0) {
		pr_err("perinit: get_unused_fd_flags failed: %d\n", fd);
		return false;
	}

	len = snprintf(fd_path, sizeof(fd_path), "/proc/self/fd/%d", fd);
	replacement = nksu_user_stack_buffer_nofault(fd_path, len + 1);
	if (!replacement) {
		put_unused_fd(fd);
		pr_err("perinit: cannot stage fd path on the user stack\n");
		return false;
	}

	fd_install(fd, get_file(file));
	set_syscall_arg(regs, argno, (unsigned long)replacement);
	pr_info("perinit: exec wrapper via %s\n", fd_path);
	return true;
}

/*
 * init re-execs itself with execve() (not execveat): first "selinux_setup"
 * once the policy is about to be loaded, later "second_stage".  The first
 * zygote is exec'd even later, when /data is ready.
 *
 * Runs from a kprobe pre_handler (atomic context), so every user read goes
 * through the nofault helpers.  The selinux_setup redirect takes effect by
 * rewriting the probed syscall's filename register; the syscall then runs
 * normally and we never invoke it ourselves.  A failed redirected exec cannot
 * be retried from here, but the staged wrapper is a validated copy of the
 * running executable and re-execs the real init on its own, so the redirect
 * only replaces the path -- it never changes what init ends up running.
 */
static void watch_exec(struct pt_regs *regs, unsigned int argv_argno)
{
	char arg1[MAX_ARG_LEN];
	char path[NKSU_EXEC_PATH_MAX];
	int n;

	if (unlikely(current->pid == 1)) {
		n = read_argv1(regs, argv_argno, arg1, sizeof(arg1));
		if (n < 0)
			return;

		if (argv_eq(arg1, n, sizeof(arg1), "selinux_setup")) {
			WRITE_ONCE(boot_stage, INIT_SELINUX_SETUP);
			pr_info("init entered selinux_setup\n");
#if LINUX_VERSION_CODE >= KERNEL_VERSION(4, 17, 0)
			/*
			 * The perinit wrapper redirect is a >= 4.17 boot flow;
			 * the native-entry (4.9/4.14) devices never used it.
			 */
			if (!READ_ONCE(preinit_redirected) &&
			    redirect_init_path(regs, argv_argno - 1))
				WRITE_ONCE(preinit_redirected, true);
#endif
			notify_stage();
		} else if (argv_eq(arg1, n, sizeof(arg1), "second_stage")) {
			WRITE_ONCE(boot_stage, INIT_SECOND_STAGE);
			pr_info("init entered second_stage\n");
			notify_stage();
		}
		return;
	}

	if (READ_ONCE(zygote_seen))
		return;

	if (unlikely(!uid_eq(current_euid(), GLOBAL_ROOT_UID)))
		return;

	n = get_path_arg_nofault(regs, argv_argno - 1, path, sizeof(path));
	if (n < 0 || !exec_path_is_app_process(path, n))
		return;

	n = read_argv1(regs, argv_argno, arg1, sizeof(arg1));
	if (n > 0 && argv_eq(arg1, n, sizeof(arg1), "-Xzygote")) {
		WRITE_ONCE(zygote_seen, true);
		pr_info("zygote is starting\n");
		notify_stage();
	}
}

/*
 * Stage-period-only watcher.  Unlike handle.c's steady-state hooks (which use
 * the sys_enter tracepoint + TIF_SYSCALL_TRACEPOINT), this one must be live
 * from the first-stage (vendor_boot) load, before any managed thread exists.
 * It follows init through execve/execveat with a kprobe on the exec entry --
 * no sys_call_table rewrite, so nothing depends on a kernel's table layout --
 * and is removed by unload_temp_syscall() at the zygote stage.  The control-fd
 * prctl grant lives in manager/daemon.c and is armed earlier, at second_stage.
 */
#if IS_ENABLED(CONFIG_KPROBES)

#if defined(__aarch64__)
#define NKSU_EXECVE_SYMBOL "sys_execve"
#define NKSU_EXECVEAT_SYMBOL "sys_execveat"
#define NKSU_EXECVE_WRAPPER_SYMBOL "__arm64_sys_execve"
#define NKSU_EXECVEAT_WRAPPER_SYMBOL "__arm64_sys_execveat"
#elif defined(__x86_64__)
#define NKSU_EXECVE_SYMBOL "sys_execve"
#define NKSU_EXECVEAT_SYMBOL "sys_execveat"
#define NKSU_EXECVE_WRAPPER_SYMBOL "__x64_sys_execve"
#define NKSU_EXECVEAT_WRAPPER_SYMBOL "__x64_sys_execveat"
#else
#error "unsupported arch"
#endif

static typeof(register_kprobe) *nksu_register_kprobe;
static typeof(unregister_kprobe) *nksu_unregister_kprobe;
/* set when the probes sit on the pt_regs-taking wrappers */
static bool nksu_exec_entry_ptregs;

/*
 * Registers holding the syscall arguments.  For the wrappers the probed
 * function's first argument is the syscall pt_regs.  For sys_execve itself it
 * depends on the release: a native entry has the arguments in its own
 * registers, while the pt_regs-based ones pass the task's syscall pt_regs.
 * That pointer is the frame at the top of the current kernel stack, which no
 * user-space filename argument can ever equal, so compare against it.
 */
static struct pt_regs *nksu_exec_regs(struct pt_regs *regs)
{
	unsigned long arg0 = get_syscall_arg(regs, 0);

	if (READ_ONCE(nksu_exec_entry_ptregs) || arg0 == (unsigned long)task_pt_regs(current))
		return (struct pt_regs *)arg0;
	return regs;
}

static int __nocfi nksu_execve_pre(struct kprobe *p, struct pt_regs *regs)
{
	struct pt_regs *sysregs = nksu_exec_regs(regs);

	(void)p;
	if (likely(sysregs))
		watch_exec(sysregs, 1);
	return 0;
}

static int __nocfi nksu_execveat_pre(struct kprobe *p, struct pt_regs *regs)
{
	struct pt_regs *sysregs = nksu_exec_regs(regs);

	(void)p;
	if (likely(sysregs))
		watch_exec(sysregs, 2);
	return 0;
}

static struct kprobe nksu_kp_execve = {
	.symbol_name = NKSU_EXECVE_SYMBOL,
	.pre_handler = nksu_execve_pre,
};

static struct kprobe nksu_kp_execveat = {
	.symbol_name = NKSU_EXECVEAT_SYMBOL,
	.pre_handler = nksu_execveat_pre,
};

static bool temp_syscall_loaded;
static bool execveat_probe_armed;

int __nocfi load_temp_syscall(void)
{
	int ret;

	if (!nksu_register_kprobe) {
		nksu_register_kprobe =
			(typeof(register_kprobe) *)NKSU_KSYM_LOOKUP("register_kprobe");
		nksu_unregister_kprobe =
			(typeof(unregister_kprobe) *)NKSU_KSYM_LOOKUP("unregister_kprobe");
	}
	if (!nksu_register_kprobe || !nksu_unregister_kprobe) {
		pr_err("unresolved register_kprobe/unregister_kprobe\n");
		return -ENOENT;
	}

	/*
	 * Prefer the syscall wrappers.  Their names are only a hint for the
	 * patcher's pre-flight check: a kernel without them is not an error,
	 * the probes then go on sys_execve instead.
	 */
	if (NKSU_KSYM_TRY_LOOKUP(NKSU_EXECVE_WRAPPER_SYMBOL)) {
		nksu_kp_execve.symbol_name = NKSU_EXECVE_WRAPPER_SYMBOL;
		nksu_kp_execveat.symbol_name = NKSU_EXECVEAT_WRAPPER_SYMBOL;
		WRITE_ONCE(nksu_exec_entry_ptregs, true);
	} else {
		pr_info("no %s, probing %s\n", NKSU_EXECVE_WRAPPER_SYMBOL,
			NKSU_EXECVE_SYMBOL);
	}

	/* A probe that once failed registration keeps a stale .addr. */
	nksu_kp_execve.addr = NULL;
	ret = nksu_register_kprobe(&nksu_kp_execve);
	if (ret) {
		pr_err("register_kprobe(%s) failed: %d\n", NKSU_EXECVE_SYMBOL, ret);
		return ret;
	}

	/*
	 * init advances its stages with execve(); execveat is only a safety
	 * net, so a kernel without that symbol still boots with stage
	 * detection intact.
	 */
	nksu_kp_execveat.addr = NULL;
	ret = nksu_register_kprobe(&nksu_kp_execveat);
	if (ret)
		pr_warn("register_kprobe(%s) failed: %d (execveat not watched)\n",
			NKSU_EXECVEAT_SYMBOL, ret);
	else
		execveat_probe_armed = true;

	temp_syscall_loaded = true;
	pr_info("boot exec watcher armed (kprobe %s)\n", nksu_kp_execve.symbol_name);
	return 0;
}

/*
 * Remove the exec probes and release the staged wrapper.  Called once, at the
 * zygote stage (or on the unload/error path); the flags keep it idempotent.
 */
static void __nocfi unload_temp_syscall(void)
{
	if (temp_syscall_loaded) {
		temp_syscall_loaded = false;

		nksu_init_rc_exit();

		if (nksu_unregister_kprobe) {
			nksu_unregister_kprobe(&nksu_kp_execve);
			if (execveat_probe_armed)
				nksu_unregister_kprobe(&nksu_kp_execveat);
		}
		execveat_probe_armed = false;
	}

	/* Release the shmem wrapper even on the error path (load never ran). */
	if (nksu_wrapper_file) {
		fput(nksu_wrapper_file);
		nksu_wrapper_file = NULL;
	}
	/* Free any staged bytes if shmem staging was skipped or failed. */
	kvfree(nksu_wrapper_data);
	nksu_wrapper_data = NULL;
	nksu_wrapper_len = 0;
}

#else /* !CONFIG_KPROBES */

/*
 * The first-stage watcher is kprobe-only.  Without kprobes it cannot be live
 * before the tracepoint flag exists, so fail the load (fast-fail) instead of
 * booting with no stage detection.
 */
int __nocfi load_temp_syscall(void)
{
	pr_err("boot exec watcher needs CONFIG_KPROBES\n");
	return -EOPNOTSUPP;
}

static void __nocfi unload_temp_syscall(void)
{
	kvfree(nksu_wrapper_data);
	nksu_wrapper_data = NULL;
	nksu_wrapper_len = 0;
}

#endif

static int init_thread_fn(void *data)
{
#if LINUX_VERSION_CODE < KERNEL_VERSION(4, 17, 0)
	/*
	 * Pre-4.17 init does not expose the "selinux_setup"/"second_stage"
	 * argv the wrapper path matches, so arm the early stage and the SELinux
	 * hook right away (the latter waits for the policy itself) and only
	 * rely on the kprobe to spot zygote for the feature stage.
	 */
	if (nksu_components_init(NKSU_STAGE_EARLY))
		pr_err("early component init failed\n");
	if (nksu_components_init(NKSU_STAGE_SELINUX))
		pr_err("SELinux hook init failed\n");
#endif

	/*
     * The watcher follows init until the zygote starts; at that point every
     * component is up and there is nothing left to wait for, so it leaves on
     * its own.  hook_exit() asks it to leave earlier by setting init_exiting.
     * Either way it signals init_done before returning so the unload path can
     * wait for it -- see stop_init_thread() for why we never kthread_stop().
     */
	while (!READ_ONCE(init_exiting)) {
		wait_event_interruptible(stage_wq,
					 READ_ONCE(stage_pending) || READ_ONCE(init_exiting));
		if (READ_ONCE(init_exiting))
			break;

		WRITE_ONCE(stage_pending, false);

		/*
         * The policy is loaded during selinux_setup, so by second_stage we
         * can inject the nksu domain and its rules.  The early group (safe
         * mode) needs neither the policy nor /data, so it is armed here too --
         * before post-fs-data, where ncore first queries safe mode.
         * Do NOT start the module stage here: on FBE devices init's
         * second_stage runs *before* vold mounts and decrypts /data, so
         * /data/adb/modules does not exist yet (this is what made every module
         * look absent).
         */
		if (READ_ONCE(boot_stage) == INIT_SECOND_STAGE) {
			if (nksu_components_init(NKSU_STAGE_EARLY))
				pr_err("early component init failed\n");
			if (nksu_components_init(NKSU_STAGE_SELINUX))
				pr_err("SELinux hook init failed\n");
		}

		if (READ_ONCE(zygote_seen)) {
			/*
			 * Drop the temporary boot watcher first: the steady-state
			 * syscall hooks (and the daemon fd grant) must not race
			 * the kprobes' teardown.
			 */
			unload_temp_syscall();

			/* Let the execve() that announced zygote settle. */
			msleep(100);

			if (nksu_components_init(NKSU_STAGE_SELINUX))
				pr_err("SELinux hook init failed\n");
			if (nksu_components_init(NKSU_STAGE_FEATURE))
				pr_err("feature init failed\n");

			/* Zygote was the last boot stage to watch for. */
			break;
		}
	}

	complete(&init_done);
	return 0;
}

static int start_init_thread(void)
{
	reinit_completion(&init_done);
	init_thread = kthread_run(init_thread_fn, NULL, "nksu-init");
	if (IS_ERR(init_thread)) {
		int ret = PTR_ERR(init_thread);
		init_thread = NULL;
		pr_err("create init thread failed: %d\n", ret);
		return ret;
	}
	return 0;
}

static void stop_init_thread(void)
{
	if (!init_thread)
		return;

	/*
     * The watcher may already have exited on its own after the zygote stage,
     * so kthread_stop() would dereference a freed task_struct.  Ask it to
     * leave and wait for it to signal init_done instead; once complete() has
     * run no further module code executes, so it is safe to tear down.
     */
	WRITE_ONCE(init_exiting, true);
	wake_up_interruptible(&stage_wq);
	wait_for_completion(&init_done);
	init_thread = NULL;
}

int hook_init(void)
{
	int ret;

	nksu_stage_wrapper();

#if IS_ENABLED(CONFIG_KPROBES) && LINUX_VERSION_CODE >= KERNEL_VERSION(4, 17, 0)
	/*
	 * Freeze the wrapper into shmem now, in process context, so the atomic
	 * kprobe redirect only has to install an fd and swap a pointer.  A
	 * failure here is not fatal: the watcher still tracks boot stages, the
	 * selinux_setup redirect is just skipped and init execs normally.
	 */
	ret = nksu_stage_wrapper_shmem();
	if (ret)
		pr_warn("perinit: shmem staging failed: %d, redirect disabled\n", ret);
#endif

	ret = load_temp_syscall();
	if (ret)
		goto err_dispatch;

	ret = start_init_thread();
	if (ret)
		goto err_dispatch;

	/*
     * Inject the KernelSU-style init.rc rc (read/fstat proxy) and write the
     * userspace module loader.  This is not fatal: without it init.rc is
     * untouched and modules simply do not come up.
     */
	ret = nksu_init_rc_init();
	if (ret) {
		pr_err("init.rc injection failed: %d\n", ret);
		goto err_thread;
	}

	return 0;

err_thread:
	stop_init_thread();

err_dispatch:
	unload_temp_syscall();
	return ret;
}

void hook_exit(void)
{
	stop_init_thread();
	nksu_components_exit_from(NKSU_STAGE_EARLY);
	unload_temp_syscall();
	kvfree(nksu_wrapper_data);
	nksu_wrapper_data = NULL;
	nksu_wrapper_len = 0;
}
