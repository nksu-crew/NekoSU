// SPDX-License-Identifier: GPL-3.0-or-later
#include <linux/kernel.h>
#include <linux/sched.h>
#include <linux/uaccess.h>
#include <linux/errno.h>
#include <asm/ptrace.h>
#include "klog.h"

#define MAX_ARG_CNT 64
#define MAX_ARG_LEN 256

static inline unsigned long regs_arg(struct pt_regs *regs, unsigned int argno)
{
#if defined(__aarch64__)
	if (unlikely(argno > 5))
		return 0;
	return regs->regs[argno];
#elif defined(__x86_64__)
	switch (argno) {
	case 0:
		return regs->di;
	case 1:
		return regs->si;
	case 2:
		return regs->dx;
	case 3:
		return regs->r10;
	case 4:
		return regs->r8;
	case 5:
		return regs->r9;
	default:
		return 0;
	}
#else
#error "unsupported arch"
#endif
}

static inline const char __user *const __user *regs_uargv(struct pt_regs *regs, unsigned int argno)
{
	return (const char __user *const __user *)regs_arg(regs, argno);
}

static int get_argvx_at(const char __user *const __user *uargv, unsigned int idx, char *buf,
			size_t len)
{
	const char __user *uarg;
	long n;

	if (unlikely(!uargv || !buf || len < 2))
		return -EINVAL;

	if (unlikely(get_user(uarg, &uargv[idx])))
		return -EFAULT;

	if (!uarg)
		return 0;

	n = strncpy_from_user(buf, uarg, len);
	if (unlikely(n < 0))
		return -EFAULT;

	return (int)n;
}

static int get_argc_at(const char __user *const __user *uargv)
{
	int i;

	if (unlikely(!uargv))
		return -EINVAL;

	for (i = 0; i < MAX_ARG_CNT; i++) {
		const char __user *uarg;
		if (unlikely(get_user(uarg, &uargv[i])))
			return -EFAULT;
		if (!uarg)
			return i;
	}
	return MAX_ARG_CNT;
}

int get_argvx(struct pt_regs *regs, unsigned int argno, unsigned int idx, char *buf, size_t len)
{
	if (unlikely(!current->mm || idx >= MAX_ARG_CNT))
		return -EINVAL;

	return get_argvx_at(regs_uargv(regs, argno), idx, buf, len);
}

unsigned long get_syscall_arg(struct pt_regs *regs, unsigned int argno)
{
	return regs_arg(regs, argno);
}

void set_syscall_arg(struct pt_regs *regs, unsigned int argno, unsigned long value)
{
#if defined(__aarch64__)
	if (unlikely(argno > 5))
		return;
	regs->regs[argno] = value;
#elif defined(__x86_64__)
	switch (argno) {
	case 0:
		regs->di = value;
		break;
	case 1:
		regs->si = value;
		break;
	case 2:
		regs->dx = value;
		break;
	case 3:
		regs->r10 = value;
		break;
	case 4:
		regs->r8 = value;
		break;
	case 5:
		regs->r9 = value;
		break;
	default:
		break;
	}
#endif
}

/*
 * Read a plain string argument (not an argv entry).  Used for the exec
 * filename: execve arg0, execveat arg1.  One bounded copy_from_user, and the
 * buffer is always NUL-terminated on success.
 */
int get_path_arg(struct pt_regs *regs, unsigned int argno, char *buf, size_t len)
{
	const char __user *upath;
	long n;

	if (unlikely(!current->mm || !buf || len < 2))
		return -EINVAL;

	upath = (const char __user *)regs_arg(regs, argno);
	if (unlikely(!upath))
		return -EINVAL;

	n = strncpy_from_user(buf, upath, len);
	if (unlikely(n < 0))
		return -EFAULT;

	buf[len - 1] = '\0';
	return (int)n;
}

int get_argc(struct pt_regs *regs, unsigned int argno)
{
	if (unlikely(!current->mm))
		return -EINVAL;

	return get_argc_at(regs_uargv(regs, argno));
}

/* ---------------------------------------------------------------- nofault */
/*
 * The boot exec watcher is driven from a kprobe, which runs in atomic context.
 * It must never fault a user page (that can sleep), so its argument reads go
 * through the nofault primitives below.  They are built from the arch inline
 * __copy_*_inatomic()/__get_user() under pagefault_disable(), so they need no
 * exported helper symbols and are safe on GKI KMI kernels.
 *
 * The copies are preceded by access_ok(): the inatomic primitives alone do
 * not reject kernel addresses, and these run on pointers taken straight from
 * a user-controlled syscall argument.
 */
long nksu_copy_from_user_nofault(void *dst, const void __user *src, size_t n)
{
	unsigned long left;

	if (!access_ok(src, n))
		return -EFAULT;

	pagefault_disable();
	left = __copy_from_user_inatomic(dst, src, n);
	pagefault_enable();

	return left ? -EFAULT : 0;
}

long nksu_strncpy_from_user_nofault(char *dst, const void __user *src, long count)
{
	long i;

	if (!dst || !src || count <= 0)
		return -EINVAL;
	if (!access_ok(src, count))
		return -EFAULT;

	pagefault_disable();
	for (i = 0; i < count - 1; i++) {
		char c;

		if (__get_user(c, (const char __user *)src + i))
			break;
		dst[i] = c;
		if (!c)
			break;
	}
	pagefault_enable();

	dst[i] = '\0';
	return i;
}

static int get_argvx_at_nofault(const char __user *const __user *uargv, unsigned int idx,
				char *buf, size_t len)
{
	const char __user *uarg;
	long n;

	if (unlikely(!uargv || !buf || len < 2))
		return -EINVAL;

	if (unlikely(nksu_copy_from_user_nofault(&uarg, &uargv[idx], sizeof(uarg))))
		return -EFAULT;

	if (!uarg)
		return 0;

	n = nksu_strncpy_from_user_nofault(buf, uarg, len);
	if (unlikely(n < 0))
		return (int)n;

	return (int)n;
}

int get_argvx_nofault(struct pt_regs *regs, unsigned int argno, unsigned int idx, char *buf,
		      size_t len)
{
	if (unlikely(!current->mm || idx >= MAX_ARG_CNT))
		return -EINVAL;

	return get_argvx_at_nofault(regs_uargv(regs, argno), idx, buf, len);
}

int get_path_arg_nofault(struct pt_regs *regs, unsigned int argno, char *buf, size_t len)
{
	const char __user *upath;
	long n;

	if (unlikely(!current->mm || !buf || len < 2))
		return -EINVAL;

	upath = (const char __user *)regs_arg(regs, argno);
	if (unlikely(!upath))
		return -EINVAL;

	n = nksu_strncpy_from_user_nofault(buf, upath, len);
	if (unlikely(n < 0))
		return (int)n;

	buf[len - 1] = '\0';
	return (int)n;
}
