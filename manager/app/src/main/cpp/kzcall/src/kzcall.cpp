// SPDX-License-Identifier: GPL-3.0-or-later
#include "kzcall.hpp"

#include "uapi/ioctl.h"

#include <dirent.h>
#include <sys/ioctl.h>
#include <sys/prctl.h>
#include <unistd.h>

#include <cerrno>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

namespace nc {

namespace {

constexpr const char *kFmacCtlName = "[fmac_ctl]";

bool ends_with_local(const char *s, const char *suffix) {
    size_t ls = strlen(s), lf = strlen(suffix);
    return ls >= lf && memcmp(s + ls - lf, suffix, lf) == 0;
}

int driver_fd() {
    static int cached = -1;
    if (cached >= 0)
        return cached;

    /* Ask the kernel to attach the control fd (manager process); ignore
     * failure because ncore already inherits one from the kernel. */
    prctl(NKSU_PRCTL_GET_CTL_FD, 0, 0, 0, 0);

    DIR *dir = opendir("/proc/self/fd");
    if (!dir)
        return -errno;
    int found = -1;
    while (dirent *ent = readdir(dir)) {
        char *end = nullptr;
        long fd = strtol(ent->d_name, &end, 10);
        if (!end || *end != '\0' || fd < 0)
            continue;
        std::string link = "/proc/self/fd/" + std::string(ent->d_name);
        char target[256];
        ssize_t n = readlink(link.c_str(), target, sizeof(target) - 1);
        if (n <= 0)
            continue;
        target[n] = '\0';
        if (ends_with_local(target, kFmacCtlName)) {
            found = static_cast<int>(fd);
            break;
        }
    }
    closedir(dir);
    if (found < 0)
        return -ENODEV;
    cached = found;
    return cached;
}

} // namespace

int kz_ioc(unsigned long cmd, void *arg) {
    int fd = driver_fd();
    if (fd < 0)
        return fd;

    int ret = static_cast<int>(ioctl(fd, cmd, arg));
    if (ret < 0)
        return -errno;
    return ret;
}

int kz_set_manager_uid(uint32_t uid) { return kz_ioc(IOC_SET_MANAGER_UID, &uid); }

int kz_set_sepolicy(const std::vector<uint8_t> &payload) {
    if (payload.empty())
        return 0;
    if (payload.size() > UINT32_MAX)
        return -E2BIG;
    struct nksu_buf_cmd cmd = {};
    cmd.data = static_cast<__u64>(reinterpret_cast<uintptr_t>(payload.data()));
    cmd.size = static_cast<__u32>(payload.size());
    return kz_ioc(IOC_SET_SEPOLICY, &cmd);
}

int kz_report_boot_complete(void) { return kz_ioc(IOC_MILESTONE, nullptr); }

int kz_set_init_pgrp(void) { return kz_ioc(IOC_SET_INIT_PGRP, nullptr); }

int kz_check_kernel_safemode(bool *enabled) {
    struct nksu_safemode_cmd cmd = {};
    int ret = kz_ioc(IOC_GET_SAFEMODE, &cmd);
    if (ret < 0)
        return ret;
    if (enabled)
        *enabled = (cmd.enabled != 0);
    return 0;
}

} // namespace nc
