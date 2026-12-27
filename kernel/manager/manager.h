/* SPDX-License-Identifier: GPL-3.0-or-later */
#ifndef NKSU_MANAGER_H
#define NKSU_MANAGER_H

#include <linux/types.h>

bool is_manager(void);

/* True when uid is the currently verified manager's UID.  Used by the profile
 * store to keep the manager's own entry out of allow.profile: it is re-granted
 * each boot by ncore's verified IOC_SET_MANAGER_UID, so a stale entry must
 * never survive an authoritative failed verification (or a reinstall that
 * changes the UID). */
bool is_manager_uid(uid_t uid);

/*
 * IOC_SET_MANAGER_UID: verify that the calling executable is a signed ncore,
 * then grant the submitted UID the default profile and remember it as the
 * manager.  Only a genuine ncore may reach it.
 */
int ioc_set_manager_uid(const __u32 __user *data);

#endif /* NKSU_MANAGER_H */
