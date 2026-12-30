/* SPDX-License-Identifier: GPL-3.0-or-later */
#ifndef NKSU_MANAGER_H
#define NKSU_MANAGER_H

#include <linux/types.h>

bool is_manager(void);
bool is_manager_uid(uid_t uid);

/* Serialized by the package observer. */
int nksu_manager_refresh(void);
void nksu_manager_revoke(void);

#define NKSU_PACKAGES_DIR "/data/system"
#define NKSU_PACKAGES_NAME "packages.xml"

#endif /* NKSU_MANAGER_H */
