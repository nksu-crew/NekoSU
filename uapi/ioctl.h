/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * NekoSU kernel/userspace control interface (UAPI).
 *
 * This header is the single source of truth for:
 *   - the prctl opcodes used to obtain the kernel's control file descriptors,
 *   - the single multiplexed ioctl (IOC_CMD) and its flag set,
 *   - the on-wire payload layout of every flag.
 *
 * It is included by the kernel module (kernel/manager/ioctl.h) and the ncore
 * userspace runtime (neko/ncore); the Compose manager reaches the same ABI
 * through its C++ JNI bridge (manager/app/src/main/cpp/neko_jni.cpp).  Keep it
 * portable between kernel and userspace:
 * only <linux/ioctl.h> and <linux/types.h> may be used.
 */
#ifndef NKSU_UAPI_IOCTL_H
#define NKSU_UAPI_IOCTL_H

#include <linux/ioctl.h>
#include <linux/types.h>

/* static_assert that works in both kernel C11 and userspace C++. */
#ifndef NKSU_STATIC_ASSERT
#if defined(__cplusplus)
#define NKSU_STATIC_ASSERT(cond, msg) static_assert(cond, msg)
#elif defined(__STDC_VERSION__) && __STDC_VERSION__ >= 201112L
#define NKSU_STATIC_ASSERT(cond, msg) _Static_assert(cond, msg)
#else
#define NKSU_STATIC_ASSERT(cond, msg)
#endif
#endif

#define IOC_MAGIC 'F'
#define IOC_CMD_NR 0
#define IOC_CMD _IOWR(IOC_MAGIC, IOC_CMD_NR, struct fmac_ioc)

enum fmac_flag {
	IOC_GET_SHM = 0,
	IOC_BIND_EVT = 1,
	IOC_CHK_WRITE = 2,
	IOC_SEL_ADD_RULE = 9,
	IOC_SET_PROFILE = 10,
	IOC_SET_SEPOLICY = 12,
	IOC_GET_PROFILES = 13,
	IOC_GET_VERSION = 14,
	IOC_FEATURE_LIST = 15,
	IOC_FEATURE_GET = 16,
	IOC_FEATURE_SET = 17,
	IOC_GET_SAFEMODE = 18,
	IOC_MILESTONE = 19,
	IOC_SET_INIT_PGRP = 20,
	IOC_ADD_TRY_UMOUNT = 21,
	IOC_WIPE_UMOUNT = 22,
	IOC_SET_MANAGER_UID = 24,
	IOC_REMOVE_PROFILE = 25,
};

#define NKSU_PROFILE_TEXT_MAX (64 * 1024)
#define NKSU_FEATURE_TEXT_MAX 1024

struct fmac_ioc {
	__u32 flag;
	__u32 size;
	__u8 data[];
};

/* 各 flag 的 data 布局 */
#define FMAC_DATA_UID 4
#define FMAC_DATA_EFD 4
#define FMAC_DATA_CHKWRITE 4
#define FMAC_DATA_SELRULE 264
#define FMAC_DATA_PROFILE 84
#define FMAC_DATA_FEATURE 12

/*
 * prctl opcodes.  201 and 203 are gated to the manager (is_manager-gated).
 * ncore does not use a prctl: the sched_process_exec tracepoint marks it and
 * attaches the control fd through task_work (see kernel/manager/daemon.c).
 */
#define NKSU_PRCTL_GET_SHM_FD 201
#define NKSU_PRCTL_GET_CTL_FD 203

#define FMAC_OFF_FEATURE_VALUE 4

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

/*
 * The flag payloads are a wire contract shared between kernel and userspace,
 * and the offsets are hand-written, so pin them against the element sizes at
 * compile time.  Any drift here changes the on-wire ABI.
 */
NKSU_STATIC_ASSERT(sizeof(struct fmac_ioc) == 2 * sizeof(__u32),
		   "fmac_ioc header must be two u32s");
NKSU_STATIC_ASSERT(FMAC_DATA_UID == sizeof(__u32), "IOC uid is a u32");
NKSU_STATIC_ASSERT(FMAC_DATA_EFD == sizeof(int), "IOC eventfd is an int");
NKSU_STATIC_ASSERT(FMAC_DATA_CHKWRITE == sizeof(int), "IOC chkwrite is an int");
NKSU_STATIC_ASSERT(FMAC_OFF_FEATURE_VALUE == FMAC_DATA_UID, "feature id/value layout");
NKSU_STATIC_ASSERT(FMAC_DATA_FEATURE == FMAC_OFF_FEATURE_VALUE + sizeof(__u64),
		   "feature payload size");

#endif /* NKSU_UAPI_IOCTL_H */
