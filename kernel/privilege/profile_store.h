/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * On-disk persistence for the uid profile table.
 *
 * The kernel owns the profile table: every successful mutation mirrors the
 * table to a plain-text snapshot under /data, and the snapshot is read back
 * once when /data becomes ready on boot.  Userspace no longer has to push
 * the table into the kernel on every startup.
 */
#ifndef __NKSU_PROFILE_STORE_H
#define __NKSU_PROFILE_STORE_H

#include <linux/types.h>

/*
 * Read the profile snapshot and restore the table.  Missing files are not an
 * error; malformed entries are reported and skipped.  Safe to call before
 * /data is ready (returns -ENOENT/negative without changing the table).
 */
int nksu_profile_store_load(void);

/*
 * Serialize the current table to the snapshot file.  Suppressed while a load
 * is in progress and until the boot-time load has been attempted, so an early
 * profile update can never overwrite the saved snapshot with an empty table.
 * Safe to call from process context.
 */
void nksu_profile_store_save(void);

#endif /* __NKSU_PROFILE_STORE_H */
