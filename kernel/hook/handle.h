/* SPDX-License-Identifier: GPL-3.0-or-later */
#ifndef HANDLE_H
#define HANDLE_H

struct task_struct;
struct pt_regs;

/* Install the direct syscall hooks. */
int nksu_path_init(void);
void nksu_path_exit(void);

/* Steady-state fork tracepoint propagation. */
int load_tracepoint_hook(void);
void unload_tracepoint_hook(void);

#endif /* HANDLE_H */
