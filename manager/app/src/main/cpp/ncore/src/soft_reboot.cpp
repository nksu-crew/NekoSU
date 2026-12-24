// SPDX-License-Identifier: GPL-3.0-or-later
#include "boot.hpp"

#include "boot_internal.hpp"
#include "defs.hpp"
#include "log.hpp"
#include "system_utils.hpp"
#include "util.hpp"

#include <dirent.h>
#include <fcntl.h>
#include <unistd.h>

#include <cerrno>
#include <chrono>
#include <csignal>
#include <cstdio>
#include <cstring>
#include <set>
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
// the parent so `ncore soft-reboot` returns immediately to the manager.  The
// parent waits until the daemon is fully configured and detached, matching
// ksud's daemonize flow.
bool daemonize() {
    pid_t pid = fork();
    if (pid < 0)
        throw std::runtime_error("fork failed: " + std::string(strerror(errno)));
    if (pid > 0) {
        int status = wait_pid_status(pid);
        if (!wait_status_success(status))
            throw std::runtime_error("soft reboot daemon failed to start: " +
                                     format_wait_status(status));
        return false;
    }

    detach_process_group(true);
    switch_cgroups();
    switch_mnt_ns(1);
    if (chdir("/") != 0)
        throw std::runtime_error("failed to chdir to /: " + std::string(strerror(errno)));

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

    pid = fork();
    if (pid < 0)
        throw std::runtime_error("fork failed: " + std::string(strerror(errno)));
    if (pid > 0)
        _exit(0);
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

bool is_pid_entry(const char *name) {
    if (!name || !*name)
        return false;
    for (const char *p = name; *p; p++) {
        if (*p < '0' || *p > '9')
            return false;
    }
    return true;
}

// A zombie still has a /proc entry but no longer holds binder services or files.
bool pid_is_zombie(const std::string &pid) {
    std::string path = "/proc/" + pid + "/stat";
    int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0)
        return true;
    char buf[512];
    ssize_t n = read(fd, buf, sizeof(buf) - 1);
    close(fd);
    if (n <= 0)
        return true;
    buf[n] = '\0';
    const char *paren = strrchr(buf, ')');
    if (!paren || paren[1] != ' ')
        return false;
    char state = paren[2];
    return state == 'Z' || state == 'X';
}

// Matches KernelSU's waitsys check: do not run post-fs-data while the old
// system_server is still alive and tearing down.
bool system_server_alive() {
    DIR *dir = opendir("/proc");
    if (!dir)
        return false;
    bool alive = false;
    while (dirent *ent = readdir(dir)) {
        if (!is_pid_entry(ent->d_name))
            continue;
        std::string path = std::string("/proc/") + ent->d_name + "/comm";
        int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC);
        if (fd < 0)
            continue;
        char comm[64];
        ssize_t n = read(fd, comm, sizeof(comm) - 1);
        close(fd);
        if (n <= 0)
            continue;
        comm[n] = '\0';
        while (n > 0 && (comm[n - 1] == '\n' || comm[n - 1] == '\r'))
            comm[--n] = '\0';
        if (strcmp(comm, "system_server") == 0 && !pid_is_zombie(ent->d_name)) {
            alive = true;
            break;
        }
    }
    closedir(dir);
    return alive;
}

void wait_for_boot_completed() {
    auto deadline = std::chrono::steady_clock::now() + kSoftRebootBootTimeout;
    for (;;) {
        auto value = getprop("sys.boot_completed");
        if (value && !value->empty() && *value != "0") {
            LOGI("boot completed");
            return;
        }
        if (std::chrono::steady_clock::now() >= deadline)
            throw std::runtime_error("timed out waiting for sys.boot_completed");
        std::this_thread::sleep_for(std::chrono::milliseconds(100));
    }
}

// `stop` sets ctl.stop for every service; wait for the default services and the
// old /system_server process to actually exit before post-fs-data runs again.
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
        if (system_server_alive())
            pending.push_back("system_server");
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

// Module scripts and everything they spawn are placed in the dedicated
// /sys/fs/cgroup/nksu cgroup, so killing them does not depend on pgrp/session,
// cwd or environment. The remaining checks are fallback for leftover daemons
// started before the cgroup existed or if cgroup setup was unavailable.
void kill_stale_module_processes() {
    struct ProcInfo {
        pid_t pid;
        pid_t sid;
        bool marked;
    };

    auto read_proc_file = [](const std::string &path) {
        std::string out;
        int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC);
        if (fd < 0)
            return out;
        char buf[4096];
        for (;;) {
            ssize_t n = read(fd, buf, sizeof(buf));
            if (n > 0) {
                out.append(buf, static_cast<size_t>(n));
                if (out.size() >= (1U << 20))
                    break;
            } else if (n == 0) {
                break;
            } else if (errno != EINTR) {
                break;
            }
        }
        close(fd);
        return out;
    };
    auto environ_has = [](const std::string &env, const std::string &key) {
        size_t pos = 0;
        while (pos < env.size()) {
            size_t end = env.find('\0', pos);
            if (end == std::string::npos)
                end = env.size();
            if (end - pos >= key.size() &&
                env.compare(pos, key.size(), key) == 0)
                return true;
            pos = end + 1;
        }
        return false;
    };
    auto under_module_path = [](const std::string &path) {
        return starts_with(path, "/data/adb/modules/") ||
               starts_with(path, "/data/adb/modules_update/") ||
               starts_with(path, "/data/adb/post-fs-data.d") ||
               starts_with(path, "/data/adb/service.d");
    };
    auto cmdline_has_module_path = [&](const std::string &cmdline) {
        size_t pos = 0;
        while (pos < cmdline.size()) {
            size_t end = cmdline.find('\0', pos);
            if (end == std::string::npos)
                end = cmdline.size();
            if (under_module_path(cmdline.substr(pos, end - pos)))
                return true;
            pos = end + 1;
        }
        return false;
    };

    std::set<pid_t> cgroup_pids;
    {
        std::string content = read_proc_file(path_join(kModuleCgroupPath, "cgroup.procs"));
        size_t pos = 0;
        while (pos < content.size()) {
            size_t end = content.find('\n', pos);
            if (end == std::string::npos)
                end = content.size();
            std::string line = content.substr(pos, end - pos);
            pos = end + 1;
            if (line.empty())
                continue;
            pid_t pid = static_cast<pid_t>(strtol(line.c_str(), nullptr, 10));
            if (pid > 1)
                cgroup_pids.insert(pid);
        }
    }

    std::vector<ProcInfo> procs;
    DIR *dir = opendir("/proc");
    if (!dir)
        return;
    while (dirent *ent = readdir(dir)) {
        if (!is_pid_entry(ent->d_name))
            continue;
        pid_t pid = static_cast<pid_t>(strtol(ent->d_name, nullptr, 10));
        if (pid <= 1 || pid == getpid())
            continue;

        std::string proc = std::string("/proc/") + ent->d_name;
        std::string stat = read_proc_file(proc + "/stat");
        if (stat.empty())
            continue;
        const char *comm_start = strchr(stat.c_str(), '(');
        const char *comm_end = strrchr(stat.c_str(), ')');
        if (!comm_start || !comm_end || comm_end <= comm_start)
            continue;
        std::string comm(comm_start + 1, static_cast<size_t>(comm_end - comm_start - 1));
        if (comm == "init")
            continue;
        char state = 0;
        int pgrp = -1;
        int sid = -1;
        if (sscanf(comm_end + 1, " %c %*d %d %d", &state, &pgrp, &sid) != 3)
            continue;
        if (state == 'Z' || state == 'X')
            continue;
        std::string cmdline = read_proc_file(proc + "/cmdline");
        if (cmdline.empty())
            continue; // kernel thread

        std::string env = read_proc_file(proc + "/environ");
        char link[512];
        ssize_t n = readlink((proc + "/exe").c_str(), link, sizeof(link) - 1);
        std::string exe;
        if (n > 0)
            exe.assign(link, static_cast<size_t>(n));
        n = readlink((proc + "/cwd").c_str(), link, sizeof(link) - 1);
        std::string cwd;
        if (n > 0)
            cwd.assign(link, static_cast<size_t>(n));

        bool marked = cgroup_pids.count(pid) || pgrp == 0 ||
                      environ_has(env, "NKSU_MODULE_PROCESS=") ||
                      environ_has(env, "KSU_MODULE=") ||
                      environ_has(env, "ASH_STANDALONE=") ||
                      under_module_path(exe) || under_module_path(cwd) ||
                      cmdline_has_module_path(cmdline);
        procs.push_back({pid, static_cast<pid_t>(sid), marked});
    }
    closedir(dir);

    std::set<pid_t> stale_sessions;
    pid_t self_sid = getsid(0);
    for (const auto &p : procs) {
        if (p.marked && p.sid > 0 && p.sid != self_sid)
            stale_sessions.insert(p.sid);
    }
    std::vector<pid_t> pids;
    for (const auto &p : procs) {
        if (p.marked || stale_sessions.count(p.sid))
            pids.push_back(p.pid);
    }
    if (pids.empty())
        return;

    for (pid_t pid : pids)
        (void)::kill(pid, SIGTERM);
    for (int i = 0; i < 50; i++) {
        bool alive = false;
        for (pid_t pid : pids) {
            if (!pid_is_zombie(std::to_string(pid))) {
                alive = true;
                break;
            }
        }
        if (!alive)
            break;
        std::this_thread::sleep_for(std::chrono::milliseconds(20));
    }
    for (pid_t pid : pids) {
        if (!pid_is_zombie(std::to_string(pid)))
            (void)::kill(pid, SIGKILL);
    }
    LOGI("stopped %zu stale module process(es)", pids.size());
}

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

    kill_stale_module_processes();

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
