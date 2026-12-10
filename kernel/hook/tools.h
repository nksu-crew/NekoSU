/* SPDX-License-Identifier: GPL-3.0-or-later */
#pragma once

#include <linux/types.h>
#include <linux/sched.h>
#include <linux/string.h>
#include <asm/ptrace.h>

// hook/get_arg.c

#define MAX_ARG_CNT 64
#define MAX_ARG_LEN 256

static inline bool argv_eq(const char *buf, int n, size_t buflen, const char *target)
{
	return n > 0 && (size_t)n < buflen && strcmp(buf, target) == 0;
}

int get_argvx(struct pt_regs *regs, unsigned int argno, unsigned int idx, char *buf, size_t len);

/*
 * Non-sleeping counterparts used from atomic (kprobe) context.  They read the
 * same registers but copy with pagefaults disabled, so a not-present user page
 * returns -EFAULT instead of faulting and scheduling.
 */
int get_argvx_nofault(struct pt_regs *regs, unsigned int argno, unsigned int idx, char *buf,
		      size_t len);
int get_path_arg_nofault(struct pt_regs *regs, unsigned int argno, char *buf, size_t len);

/*
 * Copy from user memory without sleeping (kprobe-safe).  Both reject kernel
 * addresses and return -EFAULT on a fault.  nksu_copy_from_user_nofault()
 * returns 0 on success; nksu_strncpy_from_user_nofault() always NUL-terminates
 * dst and returns the length copied (at most count - 1).
 */
long nksu_copy_from_user_nofault(void *dst, const void __user *src, size_t n);
long nksu_strncpy_from_user_nofault(char *dst, const void __user *src, long count);

/* Read or replace one syscall argument register (execve filename, ...). */
unsigned long get_syscall_arg(struct pt_regs *regs, unsigned int argno);
void set_syscall_arg(struct pt_regs *regs, unsigned int argno, unsigned long value);

/* Copy a plain string argument (e.g. the exec filename) into buf; the result
 * is always NUL-terminated.  Bounded to len bytes. */
int get_path_arg(struct pt_regs *regs, unsigned int argno, char *buf, size_t len);

int get_argc(struct pt_regs *regs, unsigned int argno);
