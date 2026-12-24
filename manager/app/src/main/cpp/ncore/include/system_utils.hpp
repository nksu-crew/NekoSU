// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstdint>
#include <string>

namespace nc {

void ensure_binary(const std::string &path, const void *data, size_t size,
                   bool ignore_if_exist);

void switch_mnt_ns(int pid);
void switch_cgroups();
void ensure_module_cgroup();
void enter_module_cgroup();
void set_umask(uint32_t mask);
bool has_magisk();
void detach_process_group(bool use_init_pgrp);
std::string runtime_mode();
bool is_safe_mode();

std::string manager_native_lib_dir();
void install_payload(const std::string &lib_dir, const std::string &lib_name,
                     const std::string &description, const std::string &target_path);
void install();

} // namespace nc
