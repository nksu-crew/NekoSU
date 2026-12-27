// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Manager authorization.
 *
 * Trust is anchored in the signed ncore image rather than in the manager APK:
 * ncore (whose executable is verified against the pinned signing key) reports
 * the manager package's UID through IOC_SET_MANAGER_UID and the kernel grants
 * that UID the default profile.
 */
#include "klog.h"
#include "guards.h"
#include "manager/manager.h"
#include "ncore/signature.h"
#include "ncore/daemon.h"
#include <linux/module.h>
#include <linux/fs.h>
#include <linux/uaccess.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/kernel.h>
#include <linux/mm.h>
#include <linux/sched.h>
#include <linux/cred.h>
#include <linux/mutex.h>
#include <linux/rcupdate.h>
#include <linux/uidgid.h>
#include "privilege/profile.h"
#include "hook/handle.h"

static int mark_zygote(void);

static DEFINE_MUTEX(manager_lock);
static kuid_t manager_kuid = INVALID_UID;

bool is_manager(void)
{
	kuid_t kuid = READ_ONCE(manager_kuid);

	return uid_valid(kuid) && uid_eq(current_uid(), kuid);
}

bool is_manager_uid(uid_t uid)
{
	kuid_t kuid = READ_ONCE(manager_kuid);

	return uid_valid(kuid) && __kuid_val(kuid) == uid;
}

/*
 * Drop the current manager's kernel identity and its profile entry.  Called
 * when the verified ncore reports a different manager UID or when the new
 * profile cannot be installed.
 */
static void revoke_manager(void)
{
	kuid_t old = READ_ONCE(manager_kuid);
	int ret;

	if (!uid_valid(old))
		return;

	WRITE_ONCE(manager_kuid, INVALID_UID);
	ret = nksu_profile_clear(__kuid_val(old));
	if (ret && ret != -ENOENT)
		pr_err("cannot revoke UID %u profile: %d\n", __kuid_val(old), ret);
	else
		pr_info("revoked manager UID %u\n", __kuid_val(old));
}

int ioc_set_manager_uid(const __u32 __user *data)
{
	kuid_t kuid, previous;
	u32 uid;
	int ret;

	if (!data)
		return -EINVAL;

	if (copy_from_user(&uid, data, sizeof(uid)))
		return -EFAULT;

	kuid = KUIDT_INIT(uid);
	if (!uid_valid(kuid))
		return -EINVAL;

	/*
	 * Only a genuine ncore may name the manager UID.  Its executable is
	 * verified against the pinned signing key; anything else that happens
	 * to inherit the control fd (a module script, a forked helper) is
	 * rejected here.
	 */
	ret = nksu_ncore_verify_caller();
	if (ret) {
		pr_err("refusing manager UID %u: caller is not signed ncore: %d\n", uid, ret);
		return ret;
	}

	mutex_lock(&manager_lock);
	previous = READ_ONCE(manager_kuid);
	if (!uid_eq(kuid, previous)) {
		WRITE_ONCE(manager_kuid, INVALID_UID);
		if (uid_valid(previous)) {
			ret = nksu_profile_clear(__kuid_val(previous));
			if (ret && ret != -ENOENT)
				pr_warn("cannot revoke previous UID %u profile: %d\n",
					__kuid_val(previous), ret);
		}
		WRITE_ONCE(manager_kuid, kuid);
	}

	ret = nksu_profile_set_default(uid);
	if (ret) {
		pr_err("cannot grant profile to manager UID %u: %d\n", uid, ret);
		revoke_manager();
		mutex_unlock(&manager_lock);
		return ret;
	}
	mutex_unlock(&manager_lock);

	/*
	 * The manager process and the zygote/app pool need the tracepoint mark
	 * before they can reach the prctl/profile hooks.
	 */
	if (mark_zygote())
		pr_warn("cannot mark the manager/zygote processes\n");

	pr_info("manager UID %u verified and authorized\n", uid);
	return 0;
}

static int get_task_cmdline(struct task_struct *task, char *buffer, int buflen)
{
	unsigned long arg_start, arg_end, len;
	int res = 0;
	struct mm_struct *mm __free(nksu_mmput) = get_task_mm(task);

	if (!mm)
		return 0;

	mmap_read_lock(mm);
	arg_start = mm->arg_start;
	arg_end = mm->arg_end;
	mmap_read_unlock(mm);

	len = arg_end - arg_start;
	if (len > buflen - 1)
		len = buflen - 1;

	if (len > 0) {
		res = access_process_vm(task, arg_start, buffer, len, 0);
		if (res > 0)
			buffer[res] = '\0';
		else
			buffer[0] = '\0';
	}

	return res;
}

/* Cap the thread-group snapshot; the process list is far smaller. */
#define NKSU_ZYGOTE_SNAPSHOT_MAX 4096

static int mark_zygote(void)
{
	struct task_struct *p;
	int n = 0, i;
	char *cmdline_buf __free(nksu_kfree) = kmalloc(256, GFP_KERNEL);

	if (!cmdline_buf)
		return -ENOMEM;

	struct task_struct **tasks __free(nksu_kfree) =
		kmalloc_array(NKSU_ZYGOTE_SNAPSHOT_MAX, sizeof(*tasks), GFP_KERNEL);
	if (!tasks)
		return -ENOMEM;

	/*
	 * get_task_cmdline() sleeps (it takes mmap_lock and calls
	 * access_process_vm()), so it must not run under rcu_read_lock() -- that
	 * warns "Voluntary context switch within RCU read-side critical section".
	 * Pin every candidate under RCU, then read the cmdlines after unlocking.
	 *
	 * The tracepoint flag is only ever set (and new threads inherit it), so a
	 * process already carrying it needs no re-check: skip it here and never
	 * pay for its cmdline copy.  This makes every scan after the first one
	 * touch only newly created processes.
	 */
	rcu_read_lock();
	for_each_process(p) {
		if (p->flags & PF_KTHREAD)
			continue;
		if (test_tsk_thread_flag(p, TIF_SYSCALL_TRACEPOINT))
			continue;
		if (n == NKSU_ZYGOTE_SNAPSHOT_MAX)
			break;
		get_task_struct(p);
		tasks[n++] = p;
	}
	rcu_read_unlock();

	for (i = 0; i < n; i++) {
		pid_t pid;
		uid_t uid;
		const char *label;

		p = tasks[i];
		pid = p->pid;
		rcu_read_lock();
		uid = __kuid_val(task_uid(p));
		rcu_read_unlock();

		/*
		 * Refresh an already-running authorized process: the tracepoint
		 * flag can be cleared by other tracing users between scans, so
		 * its absence does not prove this process is irrelevant.
		 *
		 * App workers may also be pre-forked (USAP on devices where it
		 * is enabled).  Match their short comm first so a failed cmdline
		 * read cannot silently leave the whole app pool unmarked.
		 */
		if (is_manager_uid(uid) || nksu_profile_has_uid(uid)) {
			label = "authorized process";
		} else if (!strncmp(p->comm, "zygote", 6) || !strncmp(p->comm, "usap", 4) ||
			   strstr(p->comm, "app_process")) {
			label = p->comm;
		} else {
			if (get_task_cmdline(p, cmdline_buf, 256) <= 0) {
				pr_warn_ratelimited("cannot read cmdline for pid=%d uid=%u\n", pid,
						    uid);
				goto next;
			}
			if (strncmp(cmdline_buf, "zygote", 6) != 0 &&
			    strncmp(cmdline_buf, "usap", 4) != 0 &&
			    !strstr(cmdline_buf, "app_process"))
				goto next;
			label = cmdline_buf;
		}

		nksu_mark_threads(p);
		pr_info(": marked %s (pid=%d, uid=%u)\n", label, pid, uid);
	next:
		put_task_struct(p);
	}

	return 0;
}
