/* SPDX-License-Identifier: GPL-3.0-or-later */
#ifndef IOCTL_H
#define IOCTL_H

#include <linux/capability.h>
#include <linux/version.h>
#include <linux/build_bug.h>

/*
 * The wire contract (standard ioctl commands, argument structs and prctl
 * opcodes) lives in the shared UAPI header so the kernel, the manager app and
 * ncore never drift apart.
 */
#include <uapi/ioctl.h>

static inline kernel_cap_t u64_to_cap(u64 v)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 3, 0)
	kernel_cap_t res;
	res.val = v;
	return res;
#else
	kernel_cap_t cap;
	cap.cap[0] = (u32)v;
	cap.cap[1] = (u32)(v >> 32);
	return cap;
#endif
}

int fmac_ctlfd_get(void);
int fmac_manager_ctlfd_get(void);

#endif /* IOCTL_H */
