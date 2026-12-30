// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * ncore image bootstrap.
 *
 * At boot the kernel walks /data/app for the signed libncore.so and libsu.so
 * that PackageManager extracted from the manager APK, verifies the RSA-4096
 * signatures appended by the Gradle/CMake build and installs the verified images as
 * /data/adb/ncore and /data/adb/su.  It then runs the verified ncore's
 * `install` command to extract the runtime assets and link the daemon.
 *
 * fsnotify watches /data/system/packages.xml.  PackageManagerService only
 * writes that file once /data is mounted and the package database is usable,
 * so the event doubles as the "data is ready" trigger (and retries the
 * bootstrap whenever packages change).
 */
#include "klog.h"
#include "guards.h"
#include "ncore/app_scan.h"
#include "ncore/bootstrap.h"
#include "ncore/file_ops.h"
#include "ncore/paths.h"
#include "ncore/signature.h"
#include "boot/safe_mode.h"
#include "manager/feature.h"
#include "manager/manager.h"
#include "privilege/profile.h"
#include "privilege/profile_store.h"
#include <linux/module.h>
#include <linux/fs.h>
#include <linux/uaccess.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/namei.h>
#include <linux/dcache.h>
#include <linux/mount.h>
#include <linux/path.h>
#include <linux/kernel.h>
#include <linux/mm.h>
#include <linux/sched.h>
#include <linux/wait.h>
#include <linux/delay.h>
#include <linux/jiffies.h>
#include <linux/atomic.h>
#include <linux/fsnotify_backend.h>
#include <linux/cred.h>
#include <linux/capability.h>
#include <linux/workqueue.h>
#include <linux/uidgid.h>
#include <linux/limits.h>
#include <asm/ptrace.h>
#include <asm/unistd.h>
#include "selinux/selinux.h"
#include "hook/handle.h"
#include "hook/syscall.h"
#include "lib/spawn/spawn.h"
#include "lib/symbol/symbol_compat.h"

#define PKGWATCH_MASK (FS_MOVE | FS_CLOSE_WRITE | FS_DELETE | FS_EVENT_ON_CHILD)

static struct fsnotify_group *pkgwatch_group;
static struct fsnotify_mark *pkgwatch_mark;
static bool pkgwatch_shutdown;

/*
 * Whether /data/adb/ncore is known to be present.  Set by the (sleepable)
 * bootstrap; read by the su tracepoint hook, which must not sleep.
 */
static bool daemon_ready;

bool is_daemon_ready(void)
{
	return READ_ONCE(daemon_ready);
}

/* Serialize the initial scan with package changes. */
static DEFINE_MUTEX(bootstrap_mutex);
static bool profile_snapshot_loaded;
static bool feature_snapshot_loaded;

/*
 * Run the verified ncore's installer to extract runtime assets, link the
 * daemon and finish the setup; the kernel bootstrap has already installed the
 * signed ncore and su images.
 */
static int spawn_ncore_install(void)
{
	char *argv[] = { (char *)NKSU_DAEMON_BOOT_PATH, (char *)"install", NULL };
	char *envp[] = { (char *)"PATH=/sbin:/system/sbin:/system/bin:/system/xbin", NULL };
	const struct nksu_spawn_args args = {
		.path = NKSU_DAEMON_BOOT_PATH,
		.argv = argv,
		.envp = envp,
		.domain = DOMAIN_CTX,
		.wait = NKSU_SPAWN_WAIT_PROC,
	};

	return nksu_spawn(&args);
}

/*
 * Install /data/adb/ncore from the signed libncore.so PackageManager extracted
 * under /data/app.  The image is only trusted after its appended signature
 * verifies, and the whole operation runs with a cred borrowed from the nksu
 * domain to access /data.
 */
static int ncore_bootstrap(void)
{
	const struct cred *old;
	int ret = 0, scan_ret;

	guard(nksu_mutex)(&bootstrap_mutex);

	old = nksu_borrow_creds_begin();
	if (!old) {
		nksu_manager_revoke();
		pr_err("cannot borrow credentials for the ncore bootstrap\n");
		return -ENOMEM;
	}

	/* Restore snapshots only once /data is available. */
	if ((!profile_snapshot_loaded || !feature_snapshot_loaded) &&
	    nksu_kfile_exists(NKSU_PACKAGES_DIR "/" NKSU_PACKAGES_NAME)) {
		if (!READ_ONCE(profile_snapshot_loaded)) {
			int load_ret;

			load_ret = nksu_profile_store_load();
			if (load_ret)
				pr_warn("profile snapshot load failed: %d\n", load_ret);
			else {
				WRITE_ONCE(profile_snapshot_loaded, true);
				pr_info("profile snapshot loaded: %u entries\n",
					nksu_profile_count());
			}
		}
		if (!READ_ONCE(feature_snapshot_loaded)) {
			int load_ret;

			load_ret = nksu_feature_store_load();
			if (load_ret)
				pr_warn("feature snapshot load failed: %d\n", load_ret);
			else {
				WRITE_ONCE(feature_snapshot_loaded, true);
				pr_info("feature snapshot loaded\n");
			}
		}
	}

	/* The watch outlives image installation. Always check the current file. */
	scan_ret = nksu_manager_refresh();
	if (scan_ret)
		pr_err("manager revalidation failed: %d\n", scan_ret);
	if (READ_ONCE(daemon_ready))
		goto out;

	if (nksu_kfile_exists(NKSU_DAEMON_BOOT_PATH)) {
		int ncore_verify = nksu_ncore_verify_path(NKSU_DAEMON_BOOT_PATH);
		int su_verify = nksu_ncore_verify_path(NKSU_DAEMON_SU_PATH);

		if (ncore_verify || su_verify) {
			pr_warn("existing ncore/su failed verification (%d/%d), reinstalling\n",
				ncore_verify, su_verify);
		} else {
			pr_info("ncore exists, skip!");
			WRITE_ONCE(daemon_ready, true);
			goto out;
		}
	}

	ret = nksu_app_install_ncore(NKSU_DAEMON_BOOT_PATH, NKSU_DAEMON_SU_PATH);
	if (ret == -ENOENT) {
		pr_info("no signed %s/%s pair under %s yet\n", NKSU_NCORE_LIB_NAME,
			NKSU_SU_LIB_NAME, NKSU_APP_DIR);
		goto out;
	}
	if (ret) {
		pr_err("cannot install ncore from %s: %d\n", NKSU_APP_DIR, ret);
		goto out;
	}

	/* Label nksu_file so init.rc and the ncore/su execs can run them. */
	nksu_relabel_path(NKSU_DAEMON_BOOT_PATH);
	nksu_relabel_path(NKSU_DAEMON_SU_PATH);
	WRITE_ONCE(daemon_ready, true);

	ret = spawn_ncore_install();
	if (ret)
		pr_warn("ncore install after bootstrap failed: %d\n", ret);
	ret = 0;

out:
	nksu_borrow_creds_end(old);

	/*
	 * No ncore means no module can run this boot, so volume-key safe mode
	 * has nothing to protect.  Idempotent; the safe-mode watcher is armed
	 * earlier (second_stage), so this simply stops it counting.
	 */
	if (!READ_ONCE(daemon_ready))
		nksu_safe_mode_disable();

	return ret;
}

/*
 * The parent directory survives atomic replacements. A work item coalesces
 * bursts and rereads the current path outside fsnotify and rename locks.
 */
static void pkgwatch_work_fn(struct work_struct *work)
{
	if (!READ_ONCE(pkgwatch_shutdown))
		ncore_bootstrap();
	module_put(THIS_MODULE);
}

static DECLARE_WORK(pkgwatch_work, pkgwatch_work_fn);

static void pkgwatch_defer_bootstrap(void)
{
	if (READ_ONCE(pkgwatch_shutdown) || !try_module_get(THIS_MODULE))
		return;
	if (!schedule_work(&pkgwatch_work))
		module_put(THIS_MODULE);
}

static void pkgwatch_free_mark(struct fsnotify_mark *mark)
{
	kfree(mark);
}

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 9, 0)
static int pkgwatch_handle_inode_event(struct fsnotify_mark *mark, u32 mask, struct inode *inode,
				       struct inode *dir, const struct qstr *file_name, u32 cookie)
{
	(void)mark;
	(void)mask;
	(void)inode;
	(void)dir;
	(void)cookie;

	if (!file_name || file_name->len != sizeof(NKSU_PACKAGES_NAME) - 1)
		return 0;
	if (memcmp(file_name->name, NKSU_PACKAGES_NAME, sizeof(NKSU_PACKAGES_NAME) - 1))
		return 0;

	pkgwatch_defer_bootstrap();
	return 0;
}

static const struct fsnotify_ops pkgwatch_ops = {
	.handle_inode_event = pkgwatch_handle_inode_event,
	.free_mark = pkgwatch_free_mark,
};
#else
static int pkgwatch_handle_event(struct fsnotify_group *group, struct inode *inode,
				 struct fsnotify_mark *inode_mark,
				 struct fsnotify_mark *vfsmount_mark, u32 mask, void *data,
				 int data_type, const unsigned char *file_name, u32 cookie)
{
	(void)group;
	(void)inode;
	(void)inode_mark;
	(void)vfsmount_mark;
	(void)mask;
	(void)data;
	(void)data_type;
	(void)cookie;

	if (!file_name || strlen((const char *)file_name) != sizeof(NKSU_PACKAGES_NAME) - 1)
		return 0;
	if (memcmp(file_name, NKSU_PACKAGES_NAME, sizeof(NKSU_PACKAGES_NAME) - 1))
		return 0;

	pkgwatch_defer_bootstrap();
	return 0;
}

static const struct fsnotify_ops pkgwatch_ops = {
	.handle_event = pkgwatch_handle_event,
};
#endif

static void pkgwatch_observer_exit(void)
{
	if (pkgwatch_mark) {
		fsnotify_destroy_mark(pkgwatch_mark, pkgwatch_group);
		fsnotify_put_mark(pkgwatch_mark);
		pkgwatch_mark = NULL;
	}
	if (pkgwatch_group) {
		fsnotify_put_group(pkgwatch_group);
		pkgwatch_group = NULL;
	}
}

static int pkgwatch_observer_init(void)
{
	const struct cred *old;
	struct fsnotify_mark *mark;
	struct path kpath;
	int ret;

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 0, 0)
	pkgwatch_group = fsnotify_alloc_group(&pkgwatch_ops, 0);
#else
	pkgwatch_group = fsnotify_alloc_group(&pkgwatch_ops);
#endif
	if (IS_ERR(pkgwatch_group)) {
		ret = PTR_ERR(pkgwatch_group);
		pkgwatch_group = NULL;
		return ret;
	}

	/* /data/system is only reachable under nksu's domain + full caps. */
	old = nksu_borrow_creds_begin();
	if (!old) {
		ret = -ENOMEM;
		goto out_group;
	}
	ret = kern_path(NKSU_PACKAGES_DIR, LOOKUP_FOLLOW, &kpath);
	nksu_borrow_creds_end(old);
	if (ret)
		goto out_group;

	mark = kzalloc(sizeof(*mark), GFP_KERNEL);
	if (!mark) {
		ret = -ENOMEM;
		path_put(&kpath);
		goto out_group;
	}

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 9, 0)
	fsnotify_init_mark(mark, pkgwatch_group);
#else
	fsnotify_init_mark(mark, pkgwatch_free_mark);
#endif
	mark->mask = PKGWATCH_MASK;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 4, 0)
	ret = nksu_fsnotify_add_inode_mark(mark, d_inode(kpath.dentry), 0);
#else
	ret = fsnotify_add_mark(mark, pkgwatch_group, d_inode(kpath.dentry), NULL, 0);
#endif
	path_put(&kpath);
	if (ret) {
		fsnotify_put_mark(mark);
		goto out_group;
	}

	pkgwatch_mark = mark;
	pr_info("watching %s/%s\n", NKSU_PACKAGES_DIR, NKSU_PACKAGES_NAME);
	return 0;

out_group:
	pr_warn("package observer unavailable (%d)\n", ret);
	fsnotify_put_group(pkgwatch_group);
	pkgwatch_group = NULL;
	return ret;
}

int ncore_boot_init(void)
{
	int ret;

	pr_info("ncore bootstrap starting\n");

	/* Never authorize from a one-off snapshot without a working observer. */
	WRITE_ONCE(pkgwatch_shutdown, false);
	ret = pkgwatch_observer_init();
	if (ret) {
		nksu_borrow_creds_release();
		return ret;
	}

	ret = ncore_bootstrap();
	if (ret)
		pr_err("initial ncore bootstrap failed: %d\n", ret);
	return 0;
}

void ncore_boot_exit(void)
{
	WRITE_ONCE(pkgwatch_shutdown, true);
	pkgwatch_observer_exit();
	if (cancel_work_sync(&pkgwatch_work))
		module_put(THIS_MODULE);
	nksu_manager_revoke();
	WRITE_ONCE(daemon_ready, false);
	profile_snapshot_loaded = false;
	feature_snapshot_loaded = false;
	nksu_borrow_creds_release();
}
