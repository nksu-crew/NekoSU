/* SPDX-License-Identifier: GPL-3.0-or-later */
#ifndef _HOOK_H
#define _HOOK_H

#define SU_PATH "/system/bin/su"
#define SU_PATH_LEN (sizeof(SU_PATH))

/*
 * `/system/bin/su` is redirected to the standalone C++ su executable. The
 * kernel applies the selected root profile before exec; the executable only
 * parses arguments and launches the requested shell. ncore remains the daemon
 * for manager authorization and boot services.
 */
#define REDIRECT_TARGET "/data/adb/nksu-su"
#define REDIRECT_TARGET_LEN (sizeof(REDIRECT_TARGET))

#define SH_PATH "/system/bin/sh"
#define SH_PATH_LEN (sizeof(SH_PATH))

static inline bool path_is_su(const char *p)
{
	return memcmp(p, SU_PATH, SU_PATH_LEN) == 0;
}

#endif