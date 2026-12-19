/* SPDX-License-Identifier: GPL-3.0-or-later */
#ifndef NKSU_NCORE_BOOTSTRAP_H
#define NKSU_NCORE_BOOTSTRAP_H

#include <linux/types.h>

/*
 * Boot-time ncore bootstrap.  Watches /data/system/packages.xml (which only
 * appears once /data is mounted), walks /data/app for the signed libncore.so
 * PackageManager extracted from the manager APK and installs the verified
 * image as /data/adb/ncore, along with the sibling libnksu_su.so as
 * /data/adb/nksu-su.
 */
int ncore_boot_init(void);
void ncore_boot_exit(void);

/* Verify /data/adb/ncore before /data is unmounted and remove it on failure. */
int ncore_shutdown_init(void);
void ncore_shutdown_exit(void);

/*
 * True once the bootstrap has installed (or found) /data/adb/ncore.  The su
 * hook reads this instead of touching the filesystem: it runs inside a
 * syscall tracepoint, where sleeping (kern_path) is not allowed.
 */
bool is_daemon_ready(void);

/* mkdir -p for kernel-internal paths.  Runs with the caller's creds, so callers
 * that touch /data must borrow the nksu domain first. */
int nksu_kpath_mkdir_p(const char *dir);

#endif /* NKSU_NCORE_BOOTSTRAP_H */
