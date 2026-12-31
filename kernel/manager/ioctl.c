// SPDX-License-Identifier: GPL-3.0-or-later
#include "klog.h"
#include <linux/fs.h>
#include <linux/mount.h>
#include <linux/uaccess.h>
#include <linux/anon_inodes.h>
#include <linux/version.h>
#include <linux/capability.h>
#include <linux/kernel.h>
#include <linux/mm.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/pid.h>
#include <linux/sched.h>

#include "selinux/rule.h"
#include "manager/feature.h"
#include "mount/umount.h"
#include "manager/ioctl.h"
#include "manager/manager.h"
#include "ncore/daemon.h"
#include "nksu.h"
#include "nksu_task.h"
#include "boot/safe_mode.h"
#include "privilege/profile.h"
#include "hook/handle.h"
#include "lib/symbol/symbol_compat.h"

static long ioc_sel_add_rule(const struct nksu_selrule __user *data)
{
	struct nksu_selrule arg;

	if (!data)
		return -EINVAL;

	if (copy_from_user(&arg, data, sizeof(arg)))
		return -EFAULT;

	arg.src[sizeof(arg.src) - 1] = '\0';
	arg.tgt[sizeof(arg.tgt) - 1] = '\0';
	arg.cls[sizeof(arg.cls) - 1] = '\0';
	arg.perm[sizeof(arg.perm) - 1] = '\0';

	return sepolicy_add_rule(arg.src[0] ? arg.src : NULL, arg.tgt[0] ? arg.tgt : NULL,
				 arg.cls[0] ? arg.cls : NULL, arg.perm[0] ? arg.perm : NULL,
				 arg.effect, (bool)arg.invert);
}

static long ioc_set_profile(const struct nksu_profile __user *data)
{
	struct nksu_profile profile;
	int ret;

	if (!data)
		return -EINVAL;

	if (copy_from_user(&profile, data, sizeof(profile)))
		return -EFAULT;

	profile.domain[63] = '\0';

	ret = nksu_profile_set((uid_t)profile.uid, (uid_t)profile.root_uid,
			       u64_to_cap(profile.caps), profile.domain, (int)profile.ns);
	return ret;
}

static long ioc_remove_profile(const __u32 __user *data)
{
	unsigned int uid;

	if (!data)
		return -EINVAL;
	if (copy_from_user(&uid, data, sizeof(uid)))
		return -EFAULT;

	return nksu_profile_clear((uid_t)uid);
}

/*
 * Serialize the profile table into the caller's buffer.  The manager reads it
 * from the kernel instead of keeping its own copy, so the kernel stays the
 * single source of truth.  Returns the byte count, or a negative errno.
 */
static long ioc_get_profiles(const struct nksu_buf_cmd __user *arg)
{
	struct nksu_buf_cmd cmd;
	void __user *data;
	char *buf;
	int len;

	if (!arg)
		return -EINVAL;
	if (copy_from_user(&cmd, arg, sizeof(cmd)))
		return -EFAULT;
	if (cmd.reserved || !cmd.data || cmd.size == 0 || cmd.size > NKSU_PROFILE_TEXT_MAX)
		return -EINVAL;

	data = (void __user *)(unsigned long)cmd.data;
	buf = kvmalloc(cmd.size, GFP_KERNEL);
	if (!buf)
		return -ENOMEM;

	len = nksu_profile_to_text(buf, cmd.size);
	if (len >= 0 && copy_to_user(data, buf, (size_t)len))
		len = -EFAULT;

	kvfree(buf);
	return len;
}

/* Expose the module's build version so the manager can detect a stale LKM. */
static long ioc_get_version(struct nksu_version_cmd __user *data)
{
	const char *version = nksu_version();
	size_t len = strlen(version) + 1;

	if (!data)
		return -EINVAL;
	if (len > NKSU_VERSION_TEXT_MAX)
		return -ENOSPC;

	return copy_to_user(data, version, len) ? -EFAULT : 0;
}

/* Serialize the registered features for the manager's query. */
static long ioc_feature_list(struct nksu_feature_list_cmd __user *data)
{
	char *buf;
	int len;

	if (!data)
		return -EINVAL;

	buf = kzalloc(NKSU_FEATURE_TEXT_MAX, GFP_KERNEL);
	if (!buf)
		return -ENOMEM;

	len = nksu_feature_render(buf, NKSU_FEATURE_TEXT_MAX - 1);
	if (len < 0) {
		kfree(buf);
		return len;
	}
	buf[NKSU_FEATURE_TEXT_MAX - 1] = '\0';
	if (copy_to_user(data, buf, (size_t)len + 1))
		len = -EFAULT;

	kfree(buf);
	return len;
}

static long ioc_feature_get(struct nksu_uapi_feature __user *data)
{
	struct nksu_uapi_feature feat;
	int ret;

	if (!data)
		return -EINVAL;
	if (copy_from_user(&feat, data, sizeof(feat)))
		return -EFAULT;

	ret = nksu_feature_get(feat.key, &feat.value);
	if (ret)
		return ret;

	if (copy_to_user(data, &feat, sizeof(feat)))
		return -EFAULT;
	return 0;
}

static long ioc_feature_set(const struct nksu_uapi_feature __user *data)
{
	struct nksu_uapi_feature feat;

	if (!data)
		return -EINVAL;
	if (copy_from_user(&feat, data, sizeof(feat)))
		return -EFAULT;

	return nksu_feature_set(feat.key, feat.value);
}

static long ioc_get_safemode(struct nksu_safemode_cmd __user *data)
{
	struct nksu_safemode_cmd out = {
		.enabled = nksu_safe_mode_requested() ? 1 : 0,
	};

	if (!data)
		return -EINVAL;

	return copy_to_user(data, &out, sizeof(out)) ? -EFAULT : 0;
}

static long ioc_set_init_pgrp(void)
{
	struct task_struct *p;
	struct pid *init_group;
	int err = 0;

	if (!uid_eq(current_euid(), GLOBAL_ROOT_UID))
		return -EPERM;

	write_lock_irq(&tasklist_lock);
	p = current->group_leader;
	init_group = task_pgrp(&init_task);

	if (task_session(p) != task_session(&init_task))
		err = -EPERM;
	else if (task_pgrp(p) != init_group) {
		if (!nksu_change_pid)
			err = -ENOSYS;
		else
			change_pid(p, PIDTYPE_PGID, init_group);
	}

	write_unlock_irq(&tasklist_lock);
	return err;
}

static long ioc_add_try_umount(const struct nksu_umount_cmd __user *data)
{
	struct nksu_umount_cmd cmd;

	if (!data)
		return -EINVAL;
	if (copy_from_user(&cmd, data, sizeof(cmd)))
		return -EFAULT;
	if (!memchr(cmd.path, '\0', sizeof(cmd.path)))
		return -EINVAL;
	return nksu_umount_add(cmd.path, MNT_DETACH);
}

static long ioc_set_sepolicy(const struct nksu_buf_cmd __user *arg)
{
	struct nksu_buf_cmd cmd;
	const void __user *data;

	if (!arg)
		return -EINVAL;
	if (copy_from_user(&cmd, arg, sizeof(cmd)))
		return -EFAULT;
	if (cmd.reserved || !cmd.data || cmd.size == 0)
		return -EINVAL;

	data = (const void __user *)(unsigned long)cmd.data;
	return sepolicy_apply_batch(data, cmd.size);
}

static long ioc_milestone(void)
{
	nksu_safe_mode_disable();
	return 0;
}

/* A cached manager fd must stop working when its owner loses authorization.
 * Signed ncore receives a separate fd with no manager tag. */
static char manager_fd_tag;

static long fmac_ioctl(struct file *file, unsigned int cmd, unsigned long arg)
{
	if (file->private_data == &manager_fd_tag &&
	    (!uid_eq(file->f_cred->uid, current_uid()) || !is_manager()))
		return -EACCES;

	switch (cmd) {
	case IOC_SEL_ADD_RULE:
		return ioc_sel_add_rule((const struct nksu_selrule __user *)arg);
	case IOC_SET_PROFILE:
		return ioc_set_profile((const struct nksu_profile __user *)arg);
	case IOC_REMOVE_PROFILE:
		return ioc_remove_profile((const __u32 __user *)arg);
	case IOC_SET_SEPOLICY:
		return ioc_set_sepolicy((const struct nksu_buf_cmd __user *)arg);
	case IOC_GET_PROFILES:
		return ioc_get_profiles((const struct nksu_buf_cmd __user *)arg);
	case IOC_GET_VERSION:
		return ioc_get_version((struct nksu_version_cmd __user *)arg);
	case IOC_FEATURE_LIST:
		return ioc_feature_list((struct nksu_feature_list_cmd __user *)arg);
	case IOC_FEATURE_GET:
		return ioc_feature_get((struct nksu_uapi_feature __user *)arg);
	case IOC_FEATURE_SET:
		return ioc_feature_set((const struct nksu_uapi_feature __user *)arg);
	case IOC_GET_SAFEMODE:
		return ioc_get_safemode((struct nksu_safemode_cmd __user *)arg);
	case IOC_MILESTONE:
		return ioc_milestone();
	case IOC_SET_INIT_PGRP:
		return ioc_set_init_pgrp();
	case IOC_ADD_TRY_UMOUNT:
		return ioc_add_try_umount((const struct nksu_umount_cmd __user *)arg);
	case IOC_WIPE_UMOUNT:
		nksu_umount_wipe();
		return 0;
	default:
		return -ENOTTY;
	}
}

static const struct file_operations fmac_ctl_fops = {
	.owner = THIS_MODULE,
	.unlocked_ioctl = fmac_ioctl,
#ifdef CONFIG_COMPAT
	.compat_ioctl = fmac_ioctl,
#endif
};

int fmac_ctlfd_get(void)
{
	return anon_inode_getfd("[fmac_ctl]", &fmac_ctl_fops, NULL, O_RDWR | O_CLOEXEC);
}

int fmac_manager_ctlfd_get(void)
{
	return anon_inode_getfd("[fmac_ctl]", &fmac_ctl_fops, &manager_fd_tag,
				O_RDWR | O_CLOEXEC);
}
