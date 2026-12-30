/* SPDX-License-Identifier: GPL-3.0-or-later */
#ifndef NKSU_NCORE_BOOTSTRAP_H
#define NKSU_NCORE_BOOTSTRAP_H

#include <linux/types.h>

/*
 * Boot-time ncore bootstrap.  Watches /data/system/packages.xml (which only
 * appears once /data is mounted), walks /data/app for the signed libncore.so
 * and libsu.so PackageManager extracted from the manager APK and installs the
 * verified images as /data/adb/ncore and /data/adb/su, then runs `ncore
 * install` to finish the runtime setup. The observer stays active to refresh
 * the manager identity after package changes.
 */
int ncore_boot_init(void);
void ncore_boot_exit(void);

/*
 * True once the bootstrap has installed (or found) /data/adb/ncore.  The su
 * hook reads this instead of touching the filesystem: it runs inside a
 * syscall tracepoint, where sleeping (kern_path) is not allowed.
 */
bool is_daemon_ready(void);

#endif /* NKSU_NCORE_BOOTSTRAP_H */
