// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <sys/types.h>

#include <string>
#include <vector>

namespace nc {
namespace detail {

// Fork/exec helpers shared by boot and soft-reboot flows.
pid_t spawn_process(const std::string &program, const std::vector<std::string> &args,
                    bool search_path, char *const *envp, int stdout_fd, bool stdio_null,
                    bool new_pgrp, bool child_switch_cgroups);
int wait_pid_status(pid_t pid);
bool wait_status_success(int status);
std::string format_wait_status(int status);

} // namespace detail
} // namespace nc
