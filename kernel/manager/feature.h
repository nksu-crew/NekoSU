/* SPDX-License-Identifier: GPL-3.0-or-later */
#ifndef NKSU_MANAGER_FEATURE_H
#define NKSU_MANAGER_FEATURE_H

#include <linux/types.h>

/*
 * Kernel feature toggles.
 *
 * A feature is a named, id-addressed switch with a get and a set handler (the
 * set handler may be NULL for read-only features).  The manager drives them
 * over the control fd (IOC_FEATURE_*), mirroring KernelSU's
 * ksu_register_feature_handler.
 *
 * Feature ids are a wire contract shared with the manager; keep them in sync
 * with the kernel UAPI header and the manager's ioctl implementation
 * (manager/app/src/main/kotlin/me/aqnya/nekosu/neko/NekoIoctl.kt).
 */
#define NKSU_FEATURE_SELINUX_HIDE 1
#define NKSU_FEATURE_UMOUNT 2

struct nksu_feature {
	u32 id;
	const char *name;
	int (*get)(u32 *value);
	int (*set)(u32 value);
};

int nksu_feature_register(const struct nksu_feature *feature);
int nksu_feature_get(u32 id, u32 *value);
int nksu_feature_set(u32 id, u32 value);

/* Render "<id> <name> <value>\n" for every feature into buf; returns the
 * number of bytes (NUL-terminated) or a negative errno. */
int nksu_feature_render(char *buf, size_t size);

/* Read the feature snapshot and apply every entry; values for features not
 * registered yet are deferred until their registration. */
int nksu_feature_store_load(void);

#endif /* NKSU_MANAGER_FEATURE_H */
