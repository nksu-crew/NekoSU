/* SPDX-License-Identifier: GPL-3.0-or-later */
#ifndef NKSU_TASK_H
#define NKSU_TASK_H

#include <linux/sched.h>
#include <linux/thread_info.h>
#include <linux/types.h>

/* TIF_SYSCALL_TRACEPOINT is shared with other tracers and cannot identify ncore. */
#define NKSU_TIF_NCORE 63
#define NKSU_TIF_CLONE_MNT 62
#define NKSU_TIF_IDA_ALLOC 61
#define NKSU_TIF_HIGH_MNT 60
#define NKSU_TIF_ALLOWED 59

static inline bool nksu_task_is_ncore(struct task_struct *task)
{
	return test_tsk_thread_flag(task, NKSU_TIF_NCORE);
}

static inline bool nksu_task_clone_mnt(struct task_struct *task)
{
	return test_tsk_thread_flag(task, NKSU_TIF_CLONE_MNT);
}

static inline void nksu_task_set_clone_mnt(struct task_struct *task)
{
	set_tsk_thread_flag(task, NKSU_TIF_CLONE_MNT);
}

static inline void nksu_task_clear_clone_mnt(struct task_struct *task)
{
	clear_tsk_thread_flag(task, NKSU_TIF_CLONE_MNT);
}

static inline bool nksu_task_ida_alloc(struct task_struct *task)
{
	return test_tsk_thread_flag(task, NKSU_TIF_IDA_ALLOC);
}

static inline void nksu_task_set_ida_alloc(struct task_struct *task)
{
	set_tsk_thread_flag(task, NKSU_TIF_IDA_ALLOC);
}

static inline void nksu_task_clear_ida_alloc(struct task_struct *task)
{
	clear_tsk_thread_flag(task, NKSU_TIF_IDA_ALLOC);
}

static inline bool nksu_task_high_mnt(struct task_struct *task)
{
	return test_tsk_thread_flag(task, NKSU_TIF_HIGH_MNT);
}

static inline void nksu_task_set_high_mnt(struct task_struct *task)
{
	set_tsk_thread_flag(task, NKSU_TIF_HIGH_MNT);
}

static inline void nksu_task_clear_high_mnt(struct task_struct *task)
{
	clear_tsk_thread_flag(task, NKSU_TIF_HIGH_MNT);
}

static inline bool task_is_allowed(struct task_struct *task) {
    return test_tsk_thread_flag(task, NKSU_TIF_ALLOWED);
}

#endif /* NKSU_TASK_H */
