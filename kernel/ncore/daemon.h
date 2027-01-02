/* SPDX-License-Identifier: GPL-3.0-or-later */
#ifndef NKSU_NCORE_DAEMON_H
#define NKSU_NCORE_DAEMON_H

/*
 * Steady-state grant of the control fd to root (see ncore/daemon.c).  Lets
 * ncore obtain the fd at every stage, not just before zygote.
 */
int nksu_daemon_fd_init(void);
void nksu_daemon_fd_exit(void);

#endif /* NKSU_NCORE_DAEMON_H */
