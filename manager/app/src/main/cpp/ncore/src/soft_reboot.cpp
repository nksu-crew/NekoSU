// SPDX-License-Identifier: GPL-3.0-or-later
#include "boot.hpp"

#include "boot_internal.hpp"
#include "defs.hpp"
#include "log.hpp"
#include "system_utils.hpp"
#include "util.hpp"

#include <fcntl.h>
#include <unistd.h>

#include <cerrno>
#include <chrono>
#include <cstring>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

namespace nc {

namespace {

using detail::format_wait_status;
using detail::spawn_process;
using detail::wait_pid_status;
using detail::wait_status_success;

// Detach from the caller and run in init's mount namespace. Returns false in
// the parent so `ncore soft-reboot` returns immediately to the manager.
bool daemonize() {
    detach_process_group(true);
    switch_mnt_ns(1);
    if (chdir("/") != 0)
        throw std::runtime_error("failed to chdir to /: " + std::string(strerror(errno)));

    pid_t pid = fork();
    if (pid < 0)
        throw std::runtime_error("fork failed: " + std::string(strerror(errno)));
    if (pid > 0)
        return false;

    int devnull = open("/dev/null", O_RDWR | O_CLOEXEC);
    if (devnull < 0)
        throw std::runtime_error("failed to open /dev/null: " + std::string(strerror(errno)));
    for (int fd : {STDIN_FILENO, STDOUT_FILENO, STDERR_FILENO}) {
        if (dup2(devnull, fd) < 0) {
            int err = errno;
            close(devnull);
            throw std::runtime_error("dup2 /dev/null failed: " + std::string(strerror(err)));
        }
    }
    if (devnull > STDERR_FILENO)
        close(devnull);
    return true;
}

void set_prop(const std::string &name, const std::string &value) {
    pid_t pid;
    try {
        pid = spawn_process(kResetpropPath, {kResetpropPath, "-n", name, value}, false, nullptr,
                            -1, false, false, false);
    } catch (const std::exception &e) {
        throw std::runtime_error(std::string("failed to run ") + kResetpropPath + ": " + e.what());
    }
    int status = wait_pid_status(pid);
    if (!wait_status_success(status))
        throw std::runtime_error("setting property " + name + "=" + value + " exited with " +
                                 format_wait_status(status));
}

void reset_boot_completed() {
    LOGI("reset boot complete prop to 0");
    set_prop("sys.boot_completed", "0");
    try {
        set_prop("crashrecovery.rescue_boot_count", "0");
    } catch (const std::exception &e) {
        LOGW("reset rescue boot count failed: %s", e.what());
    }
}

void wait_for_boot_completed() {
    auto deadline = std::chrono::steady_clock::now() + kSoftRebootBootTimeout;
    for (;;) {
        auto value = getprop("sys.boot_completed");
        if (!value || *value != "0") {
            LOGI("boot completed");
            return;
        }
        if (std::chrono::steady_clock::now() >= deadline)
            throw std::runtime_error("timed out waiting for sys.boot_completed");
        std::this_thread::sleep_for(std::chrono::milliseconds(100));
    }
}

// `stop` sets ctl.stop for netd/surfaceflinger/audioserver/zygote (and
// zygote_secondary when present). Wait for all of them to reach stopped.
void wait_for_services_stopped() {
    std::vector<std::string> services = {"netd", "surfaceflinger", "audioserver", "zygote"};
    std::string zygote_cfg = getprop("ro.zygote").value_or("");
    if (zygote_cfg != "zygote32" && zygote_cfg != "zygote64")
        services.push_back("zygote_secondary");

    auto deadline = std::chrono::steady_clock::now() + kSoftRebootStopTimeout;
    for (;;) {
        std::vector<std::string> pending;
        for (const auto &name : services) {
            std::string prop = "init.svc." + name;
            auto state = getprop(prop);
            if (state && !state->empty() && *state != "stopped")
                pending.push_back(name + "=" + *state);
        }
        if (pending.empty()) {
            LOGI("all default services stopped");
            return;
        }
        if (std::chrono::steady_clock::now() >= deadline)
            throw std::runtime_error("timed out waiting for services to stop: " +
                                     join(pending, ", "));
        std::this_thread::sleep_for(std::chrono::milliseconds(100));
    }
}

} // namespace

void soft_reboot() {
    if (!daemonize())
        return;

    LOGI("emulating soft_reboot!");
    try {
        reset_boot_completed();
    } catch (const std::exception &e) {
        LOGW("reset boot completed failed: %s", e.what());
    }

    run_stage("emulated-soft-reboot",
              ScriptWait::until(std::chrono::steady_clock::now() +
                                kEmulatedSoftRebootTimeout));

    LOGI("stop");
    try {
        pid_t pid = spawn_process("stop", {"stop"}, true, nullptr, -1, false, false, false);
        int status = wait_pid_status(pid);
        if (!wait_status_success(status))
            LOGW("stop exited with status: %s", format_wait_status(status).c_str());
    } catch (const std::exception &e) {
        throw std::runtime_error(std::string("stop failed: ") + e.what());
    }
    try {
        wait_for_services_stopped();
    } catch (const std::exception &e) {
        LOGW("wait for services to stop failed: %s", e.what());
    }

    LOGI("post-fs-data");
    on_post_fs_data();

    LOGI("start");
    try {
        pid_t pid = spawn_process("start", {"start"}, true, nullptr, -1, false, false, false);
        int status = wait_pid_status(pid);
        if (!wait_status_success(status))
            LOGW("start exited with status: %s", format_wait_status(status).c_str());
    } catch (const std::exception &e) {
        throw std::runtime_error(std::string("start failed: ") + e.what());
    }
    LOGI("services");
    on_services();
    try {
        wait_for_boot_completed();
    } catch (const std::exception &e) {
        LOGW("wait for boot completed failed: %s", e.what());
    }
    on_boot_completed();
}

} // namespace nc
