// SPDX-License-Identifier: GPL-3.0-or-later
#include "system_utils.hpp"

#include "assets.hpp"
#include "defs.hpp"
#include "kzcall.hpp"
#include "log.hpp"
#include "manager.hpp"
#include "resetprop.hpp"
#include "selinux.hpp"
#include "util.hpp"

#include <fcntl.h>
#include <sched.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <stdexcept>

namespace fs = std::filesystem;

namespace nc {

void ensure_binary(const std::string &path, const void *data, size_t size,
                   bool ignore_if_exist) {
    if (ignore_if_exist && path_exists(path))
        return;
    auto parent = fs::path(path).parent_path();
    if (!parent.empty())
        ensure_dir_exists(parent.string());
    remove_file_quiet(path);
    write_binary_file(path, data, size);
    if (chmod(path.c_str(), 0755) != 0)
        throw std::runtime_error("chmod failed for " + path + ": " + strerror(errno));
}

void switch_mnt_ns(int pid) {
    std::string path = "/proc/" + std::to_string(pid) + "/ns/mnt";
    int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0)
        throw std::runtime_error("open " + path + " failed: " + strerror(errno));
    std::error_code ec;
    auto cwd = fs::current_path(ec);
    int rc = setns(fd, CLONE_NEWNS);
    int saved = errno;
    close(fd);
    if (rc != 0)
        throw std::runtime_error("setns " + path + " failed: " + strerror(saved));
    if (!ec)
        fs::current_path(cwd, ec);
}

namespace {
void switch_cgroup(const std::string &grp, uint32_t pid) {
    std::string path = path_join(grp, "cgroup.procs");
    if (!path_exists(path))
        return;
    int fd = open(path.c_str(), O_WRONLY | O_APPEND | O_CLOEXEC);
    if (fd < 0)
        return;
    std::string data = std::to_string(pid);
    (void)write(fd, data.data(), data.size());
    close(fd);
}
} // namespace

void switch_cgroups() {
    uint32_t pid = static_cast<uint32_t>(getpid());
    switch_cgroup("/acct", pid);
    switch_cgroup("/dev/cg2_bpf", pid);
    switch_cgroup("/sys/fs/cgroup", pid);
    auto memcg = getprop("ro.config.per_app_memcg");
    if (!memcg.has_value() || *memcg != "false")
        switch_cgroup("/dev/memcg/apps", pid);
}

void ensure_module_cgroup() {
    if (mkdir(kModuleCgroupPath, 0755) == 0) {
        (void)chmod(kModuleCgroupPath, 0755);
        return;
    }
    if (errno != EEXIST)
        LOGW("create module cgroup %s failed: %s", kModuleCgroupPath, strerror(errno));
}

void enter_module_cgroup() {
    std::string path = path_join(kModuleCgroupPath, "cgroup.procs");
    int fd = open(path.c_str(), O_WRONLY | O_CLOEXEC);
    if (fd < 0) {
        LOGW("open %s failed: %s", path.c_str(), strerror(errno));
        return;
    }
    std::string data = std::to_string(getpid());
    ssize_t n = write(fd, data.data(), data.size());
    int err = errno;
    close(fd);
    if (n != static_cast<ssize_t>(data.size()))
        LOGW("move pid %d to module cgroup failed: %s", getpid(), strerror(err));
}

void set_umask(uint32_t mask) { umask(mask); }

bool has_magisk() {
    const char *path_env = getenv("PATH");
    if (!path_env)
        return false;
    for (const auto &dir : split(path_env, ':')) {
        if (dir.empty())
            continue;
        if (is_executable_file(path_join(dir, "magisk")))
            return true;
    }
    return false;
}

void detach_process_group(bool use_init_pgrp) {
    if (use_init_pgrp) {
        const int ret = kz_set_init_pgrp();
        if (ret >= 0)
            return;
        LOGE("failed to switch to init group: %s", strerror(-ret));
    }
    if (setpgid(0, 0) != 0)
        LOGE("failed to set process group: %s", strerror(errno));
}

bool is_safe_mode() {
    bool safemode = getprop("persist.sys.safemode") == std::optional<std::string>("1") ||
                    getprop("ro.sys.safemode") == std::optional<std::string>("1");
    LOGI("safemode: %s", safemode ? "true" : "false");
    if (safemode)
        return true;
    bool kernel = false;
    const int ret = kz_check_kernel_safemode(&kernel);
    if (ret < 0) {
        LOGW("kernel safemode query failed: %s", strerror(-ret));
        return false;
    }
    LOGI("kernel_safemode: %s", kernel ? "true" : "false");
    return kernel;
}

std::string manager_native_lib_dir() {
    std::string cert_hex = resolve_cert_hash("");
    CertHash cert_hash = parse_cert_hash(cert_hex);
    Package pkg = verify_package_signature(kPackagesXmlPath, cert_hash);
    if (pkg.native_lib_path.empty())
        throw std::runtime_error("manager package " + pkg.name + " has no native library path");
    return pkg.native_lib_path;
}

static std::optional<std::string> resolve_payload_source(const std::string &lib_dir,
                                                         const std::string &lib_name) {
    std::string direct = path_join(lib_dir, lib_name);
    if (is_file(direct))
        return direct;
    for (const char *abi : {"arm64", "arm64-v8a"}) {
        std::string candidate = path_join(path_join(lib_dir, abi), lib_name);
        if (is_file(candidate))
            return candidate;
    }
    std::error_code ec;
    for (auto &entry : fs::directory_iterator(lib_dir, ec)) {
        std::string candidate = path_join(entry.path().string(), lib_name);
        if (is_file(candidate))
            return candidate;
    }
    return std::nullopt;
}

void install_payload(const std::string &lib_dir, const std::string &lib_name,
                     const std::string &description, const std::string &target_path) {
    auto source = resolve_payload_source(lib_dir, lib_name);
    if (!source.has_value())
        throw std::runtime_error("standalone C++ " + description + " payload is missing under " +
                                 lib_dir);
    fs::path target(target_path);
    if (target.has_parent_path())
        ensure_dir_exists(target.parent_path().string());
    std::string temporary = target_path + ".tmp";
    std::error_code ec;
    fs::copy_file(*source, temporary, fs::copy_options::overwrite_existing, ec);
    if (ec) {
        remove_file_quiet(temporary);
        throw std::runtime_error("copy " + *source + " to " + temporary + " failed: " +
                                 ec.message());
    }
    if (chmod(temporary.c_str(), 0755) != 0) {
        remove_file_quiet(temporary);
        throw std::runtime_error("chmod " + temporary + " failed: " + strerror(errno));
    }
    if (rename(temporary.c_str(), target_path.c_str()) != 0) {
        int saved = errno;
        remove_file_quiet(temporary);
        throw std::runtime_error("install " + target_path + " failed: " + strerror(saved));
    }
    try {
        lsetfilecon(target_path, "u:object_r:nksu_file:s0");
    } catch (...) {
        remove_file_quiet(target_path);
        throw;
    }
}

void install() {
    ensure_dir_exists(kAdbDir);
    remove_file_quiet(kDaemonPath);
    std::error_code ec;
    fs::copy_file("/proc/self/exe", kDaemonPath, fs::copy_options::overwrite_existing, ec);
    if (ec)
        throw std::runtime_error("copy ncore failed: " + ec.message());
    if (chmod(kDaemonPath, 0755) != 0)
        throw std::runtime_error("chmod " + std::string(kDaemonPath) + " failed: " +
                                 strerror(errno));
    lsetfilecon(kDaemonPath, "u:object_r:nksu_file:s0");
    ensure_binaries(false);
    std::string lib_dir = manager_native_lib_dir();
    install_payload(lib_dir, "libsu.so", "su", kSuPath);
    install_payload(lib_dir, "libresetprop.so", "resetprop", kResetpropPath);
    if (path_exists(kDaemonPath) && !path_exists(kDaemonLinkPath)) {
        std::error_code sym_ec;
        fs::create_symlink(kDaemonPath, kDaemonLinkPath, sym_ec);
        if (sym_ec)
            throw std::runtime_error("create symlink ncore failed: " + sym_ec.message());
    }
}

std::string runtime_mode() {
    std::ifstream in("/proc/modules");
    if (!in)
        return "unknown";
    std::string line;
    while (std::getline(in, line)) {
        auto fields = split_whitespace(line);
        if (fields.size() >= 6 && fields[0] == "nksu")
            return "lkm";
    }
    return "built-in";
}

} // namespace nc
