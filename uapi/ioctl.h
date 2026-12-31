/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * NekoSU kernel/userspace control interface (UAPI).
 *
 * This header is the single source of truth for:
 *   - the prctl opcode used to obtain the kernel's control file descriptor,
 *   - every standard ioctl command and its argument layout.
 *
 * Each operation has its own ioctl request code defined with _IO/_IOR/_IOW/_IOWR,
 * so the kernel dispatches on the command itself instead of a multiplexed flag.
 * Variable-length payloads are passed through struct nksu_buf_cmd, which holds
 * a userspace pointer and its byte length.
 *
 * It is included by the kernel module (kernel/manager/ioctl.h) and the ncore
 * userspace runtime (manager/app/src/main/cpp/ncore); the Compose manager reaches the same ABI
 * through ioctl-kmp (manager/app/src/main/kotlin/me/aqnya/nekosu/neko/NekoIoctl.kt).  Keep it
 * portable between kernel and userspace:
 * only <linux/ioctl.h> and <linux/types.h> may be used.
 */
#ifndef NKSU_UAPI_IOCTL_H
#define NKSU_UAPI_IOCTL_H

#include <linux/ioctl.h>
#include <linux/types.h>

#define IOC_MAGIC 'F'

#define NKSU_PROFILE_TEXT_MAX (64 * 1024)
#define NKSU_FEATURE_TEXT_MAX 1024
#define NKSU_VERSION_TEXT_MAX 64
#define NKSU_UMOUNT_PATH_MAX 256

struct nksu_profile {
	__u32 uid;
	__u64 caps;
	char domain[64];
	__u32 ns;
	__u32 root_uid;
} __attribute__((packed));

struct nksu_selrule {
	char src[64];
	char tgt[64];
	char cls[64];
	char perm[64];
	int effect;
	int invert;
} __attribute__((packed));

struct nksu_uapi_feature {
	__u32 key;
	__u32 value;
} __attribute__((packed));

/*
 * Descriptor for variable-length ioctl payloads.  The caller supplies the
 * userspace buffer address in @data and its capacity in @size; @reserved must
 * be zero.
 */
struct nksu_buf_cmd {
	__aligned_u64 data;
	__u32 size;
	__u32 reserved;
};

struct nksu_version_cmd {
	char version[NKSU_VERSION_TEXT_MAX];
};

struct nksu_feature_list_cmd {
	char data[NKSU_FEATURE_TEXT_MAX];
};

struct nksu_safemode_cmd {
	__u8 enabled;
};

struct nksu_umount_cmd {
	char path[NKSU_UMOUNT_PATH_MAX];
};

#define IOC_SEL_ADD_RULE _IOW(IOC_MAGIC, 9, struct nksu_selrule)
#define IOC_SET_PROFILE _IOW(IOC_MAGIC, 10, struct nksu_profile)
#define IOC_SET_SEPOLICY _IOW(IOC_MAGIC, 12, struct nksu_buf_cmd)
#define IOC_GET_PROFILES _IOWR(IOC_MAGIC, 13, struct nksu_buf_cmd)
#define IOC_GET_VERSION _IOR(IOC_MAGIC, 14, struct nksu_version_cmd)
#define IOC_FEATURE_LIST _IOR(IOC_MAGIC, 15, struct nksu_feature_list_cmd)
#define IOC_FEATURE_GET _IOWR(IOC_MAGIC, 16, struct nksu_uapi_feature)
#define IOC_FEATURE_SET _IOW(IOC_MAGIC, 17, struct nksu_uapi_feature)
#define IOC_GET_SAFEMODE _IOR(IOC_MAGIC, 18, struct nksu_safemode_cmd)
#define IOC_MILESTONE _IO(IOC_MAGIC, 19)
#define IOC_SET_INIT_PGRP _IO(IOC_MAGIC, 20)
#define IOC_ADD_TRY_UMOUNT _IOW(IOC_MAGIC, 21, struct nksu_umount_cmd)
#define IOC_WIPE_UMOUNT _IO(IOC_MAGIC, 22)
/* 24 reserved: userspace may no longer assign the manager UID. */
#define IOC_REMOVE_PROFILE _IOW(IOC_MAGIC, 25, __u32)

#define NKSU_PRCTL_GET_CTL_FD 203

#endif /* NKSU_UAPI_IOCTL_H */
