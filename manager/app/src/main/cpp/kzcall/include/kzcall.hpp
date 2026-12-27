// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

namespace nc {

/* Raw control-channel call: returns the kernel ioctl value, or -errno. */
int kz_ioc(unsigned long cmd, void *arg);

int kz_set_manager_uid(uint32_t uid);
int kz_set_sepolicy(const std::vector<uint8_t> &payload);
int kz_report_boot_complete(void);
int kz_set_init_pgrp(void);
int kz_check_kernel_safemode(bool *enabled);

} // namespace nc
