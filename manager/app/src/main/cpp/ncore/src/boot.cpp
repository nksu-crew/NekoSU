// SPDX-License-Identifier: GPL-3.0-or-later
#include "boot.hpp"

#include <algorithm>
#include <cerrno>
#include <charconv>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <optional>
#include <stdexcept>
#include <string>
#include <thread>
#include <utility>
#include <vector>

#include <dirent.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <unistd.h>

#include "assets.hpp"
#include "boot_internal.hpp"
#include "defs.hpp"
#include "kzcall.hpp"
#include "log.hpp"
#include "manager.hpp"
#include "module.hpp"
#include "preinit.hpp"
#include "selinux.hpp"
#include "system_utils.hpp"
#include "util.hpp"

extern char **environ;

namespace nc {

namespace {

std::vector<std::string> build_env_storage(
    const std::vector<std::pair<std::string, std::string>> &overrides) {
    std::vector<std::string> storage;
    for (char **e = environ; e && *e; ++e) {
        const char *eq = strchr(*e, '=');
        std::string key = eq ? std::string(*e, static_cast<size_t>(eq - *e)) : std::string(*e);
        bool replaced = false;
        for (const auto &kv : overrides) {
            if (kv.first == key) {
                replaced = true;
                break;
            }
        }
        if (!replaced)
            storage.emplace_back(*e);
    }
    for (const auto &kv : overrides)
        storage.push_back(kv.first + "=" + kv.second);
    return storage;
}

std::vector<char *> build_envp(std::vector<std::string> &storage) {
    std::vector<char *> envp;
    envp.reserve(storage.size() + 1);
    for (auto &s : storage)
        envp.push_back(s.data());
    envp.push_back(nullptr);
    return envp;
}

} // namespace

namespace detail {

// Fork/exec with an error pipe so exec failures are reported like Rust's Command.
pid_t spawn_process(const std::string &program, const std::vector<std::string> &args,
                    bool search_path, char *const *envp, int stdout_fd, bool stdio_null,
                    bool new_pgrp, bool child_switch_cgroups) {
    int err_pipe[2];
    if (pipe(err_pipe) != 0)
        throw std::runtime_error("pipe failed: " + std::string(strerror(errno)));
    fcntl(err_pipe[0], F_SETFD, FD_CLOEXEC);
    fcntl(err_pipe[1], F_SETFD, FD_CLOEXEC);

    std::vector<char *> argv;
    argv.reserve(args.size() + 1);
    for (const auto &a : args)
        argv.push_back(const_cast<char *>(a.c_str()));
    argv.push_back(nullptr);

    pid_t pid = fork();
    if (pid < 0) {
        int err = errno;
        close(err_pipe[0]);
        close(err_pipe[1]);
        throw std::runtime_error("fork failed: " + std::string(strerror(err)));
    }

    if (pid == 0) {
        auto child_fail = [&](int err) {
            ssize_t ignored = write(err_pipe[1], &err, sizeof(err));
            (void)ignored;
            _exit(127);
        };
        close(err_pipe[0]);

        if (new_pgrp && setpgid(0, 0) != 0)
            child_fail(errno);
        if (child_switch_cgroups) {
            try {
                switch_cgroups();
            } catch (...) {
            }
        }
        if (stdio_null) {
            int fd = open("/dev/null", O_RDWR | O_CLOEXEC);
            if (fd < 0)
                child_fail(errno);
            if (dup2(fd, STDIN_FILENO) < 0 || dup2(fd, STDOUT_FILENO) < 0 ||
                dup2(fd, STDERR_FILENO) < 0)
                child_fail(errno);
            if (fd > STDERR_FILENO)
                close(fd);
        } else if (stdout_fd >= 0) {
            if (dup2(stdout_fd, STDOUT_FILENO) < 0)
                child_fail(errno);
            if (stdout_fd > STDERR_FILENO)
                close(stdout_fd);
        }

        if (search_path)
            execvp(argv[0], argv.data());
        else
            execve(argv[0], argv.data(), envp ? envp : environ);
        child_fail(errno);
    }

    close(err_pipe[1]);
    int child_errno = 0;
    ssize_t n;
    do {
        n = read(err_pipe[0], &child_errno, sizeof(child_errno));
    } while (n < 0 && errno == EINTR);
    close(err_pipe[0]);

    if (n == static_cast<ssize_t>(sizeof(child_errno))) {
        int status;
        while (waitpid(pid, &status, 0) < 0 && errno == EINTR) {
        }
        throw std::runtime_error("failed to run " + program + ": " + strerror(child_errno));
    }
    return pid;
}

int wait_pid_status(pid_t pid) {
    int status;
    while (waitpid(pid, &status, 0) < 0) {
        if (errno == EINTR)
            continue;
        throw std::runtime_error("waitpid failed: " + std::string(strerror(errno)));
    }
    return status;
}

bool wait_status_success(int status) {
    return WIFEXITED(status) && WEXITSTATUS(status) == 0;
}

std::string format_wait_status(int status) {
    if (WIFEXITED(status))
        return "exit status: " + std::to_string(WEXITSTATUS(status));
    if (WIFSIGNALED(status))
        return "signal: " + std::to_string(WTERMSIG(status));
    return "unknown status";
}

} // namespace detail

namespace {

using detail::format_wait_status;
using detail::spawn_process;
using detail::wait_pid_status;
using detail::wait_status_success;

uint64_t read_antibrick_count() {
    int fd = open(kAntibrickPath, O_RDONLY | O_CLOEXEC);
    if (fd < 0)
        return 0;
    std::string s;
    char buf[256];
    for (;;) {
        ssize_t n = read(fd, buf, sizeof(buf));
        if (n > 0) {
            s.append(buf, static_cast<size_t>(n));
        } else if (n == 0) {
            break;
        } else if (errno != EINTR) {
            close(fd);
            return 0;
        }
    }
    close(fd);

    std::string trimmed = trim(s);
    if (trimmed.empty())
        return 0;
    if (trimmed[0] == '+')
        trimmed.erase(0, 1);
    if (trimmed.empty())
        return 0;
    uint64_t value = 0;
    auto [ptr, ec] = std::from_chars(trimmed.data(), trimmed.data() + trimmed.size(), value);
    if (ec != std::errc() || ptr != trimmed.data() + trimmed.size())
        return 0;
    return value;
}

void clear_all_temp_configs() {
    const std::string root = kModuleConfigDir;
    if (!path_exists(root)) {
        LOGD("Config directory does not exist, nothing to clear");
        return;
    }

    DIR *dir = opendir(root.c_str());
    if (!dir)
        throw std::runtime_error("Failed to read config directory: " + root + ": " +
                                 strerror(errno));

    int cleared = 0;
    int read_err = 0;
    for (;;) {
        errno = 0;
        dirent *ent = readdir(dir);
        if (!ent) {
            read_err = errno;
            break;
        }
        std::string name = ent->d_name;
        if (name == "." || name == "..")
            continue;
        std::string path = path_join(root, name);
        if (!is_dir(path))
            continue;
        std::string tmp = path_join(path, kTempConfigName);
        if (path_exists(tmp)) {
            if (unlink(tmp.c_str()) == 0) {
                LOGD("Cleared temp config: %s", tmp.c_str());
                cleared++;
            } else {
                LOGW("Failed to clear temp config %s: %s", tmp.c_str(), strerror(errno));
            }
        }
    }
    closedir(dir);
    if (read_err != 0)
        throw std::runtime_error("Failed to read config directory: " + root + ": " +
                                 strerror(read_err));
    if (cleared > 0)
        LOGD("Cleared %d temp config file(s)", cleared);
}

void clean_trash() {
    const std::string trash = kHotInstallTrashDir;
    if (!path_exists(trash))
        return;
    const std::string old = path_join(kWorkingDir, "hot_install_trash.old");

    std::error_code ec;
    if (path_exists(old)) {
        std::filesystem::remove_all(old, ec);
        if (ec)
            LOGW("Failed to clean %s: %s", old.c_str(), ec.message().c_str());
    }
    if (rename(trash.c_str(), old.c_str()) != 0) {
        LOGW("Failed to move %s: %s", trash.c_str(), strerror(errno));
        return;
    }
    try {
        (void)spawn_process(kBusyboxPath, {kBusyboxPath, "rm", "-rf", old}, false, nullptr, -1,
                            true, false, false);
    } catch (const std::exception &e) {
        LOGW("Failed to spawn trash removal: %s", e.what());
        std::error_code rm_ec;
        std::filesystem::remove_all(old, rm_ec);
        if (rm_ec)
            LOGW("Failed to clean %s: %s", old.c_str(), rm_ec.message().c_str());
    }
}

void catch_bootlog(const std::string &logname, const std::vector<std::string> &command) {
    ensure_dir_exists(kLogDir);
    const std::string bootlog = path_join(kLogDir, logname + ".log");
    const std::string oldbootlog = path_join(kLogDir, logname + ".old.log");

    if (path_exists(bootlog)) {
        if (rename(bootlog.c_str(), oldbootlog.c_str()) != 0)
            throw std::runtime_error("rename " + bootlog + " failed: " + strerror(errno));
    }

    int fd = open(bootlog.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0666);
    if (fd < 0)
        throw std::runtime_error("cannot create " + bootlog + ": " + strerror(errno));

    std::vector<std::string> args = {"timeout", "-s", "9", kBootlogTimeout};
    args.insert(args.end(), command.begin(), command.end());
    try {
        (void)spawn_process("timeout", args, true, nullptr, fd, false, true, true);
    } catch (const std::exception &e) {
        close(fd);
        LOGW("Failed to start logcat: %s", e.what());
        return;
    }
    close(fd);
}

std::optional<std::string> get_metamodule_path() {
    const std::string link_path = "/data/adb/metamodule";
    std::error_code ec;
    auto st = std::filesystem::symlink_status(link_path, ec);
    if (!ec && std::filesystem::is_symlink(st)) {
        auto target = std::filesystem::read_symlink(link_path, ec);
        if (!ec) {
            std::filesystem::path resolved =
                target.is_absolute() ? target
                                     : std::filesystem::path(dirname_of(link_path)) / target;
            std::string resolved_str = resolved.string();
            if (path_exists(resolved_str) && is_dir(resolved_str))
                return resolved_str;
            LOGW("Metamodule symlink points to non-existent path: %s", resolved_str.c_str());
        }
    }

    std::optional<std::string> result;
    try {
        foreach_module(ModuleType::All, [&](const std::string &module_path) {
            try {
                auto props = read_module_prop(module_path);
                auto it = props.find("metamodule");
                if (it == props.end())
                    return;
                std::string value = trim(it->second);
                if (value == "1" || to_lower(value) == "true") {
                    LOGI("Found metamodule in modules directory: %s", module_path.c_str());
                    result = module_path;
                }
            } catch (...) {
            }
        });
    } catch (...) {
    }
    return result;
}

std::optional<std::string> get_metamodule_id() {
    auto path = get_metamodule_path();
    if (!path)
        return std::nullopt;
    std::string id = basename_of(*path);
    if (id.empty())
        return std::nullopt;
    return id;
}

std::optional<std::string> check_metamodule_script(const std::string &script_name) {
    auto metamodule_path = get_metamodule_path();
    if (!metamodule_path)
        return std::nullopt;
    if (path_exists(path_join(*metamodule_path, kDisableFileName))) {
        LOGI("Metamodule is disabled, skipping %s", script_name.c_str());
        return std::nullopt;
    }
    std::string script_path = path_join(*metamodule_path, script_name);
    if (!path_exists(script_path))
        return std::nullopt;
    return script_path;
}

void metamodule_exec_stage_script(const std::string &stage, ScriptWait wait) {
    auto script = check_metamodule_script(stage + ".sh");
    if (!script)
        return;
    LOGI("Executing metamodule %s.sh", stage.c_str());
    exec_script(*script, wait);
    LOGI("Metamodule %s.sh executed successfully", stage.c_str());
}

void metamodule_exec_mount_script(const std::string &module_dir) {
    auto script = check_metamodule_script(kMetamoduleMountScript);
    if (!script)
        return;

    LOGI("Executing mount script for metamodule");
    auto overrides = get_common_script_envs(get_metamodule_id());
    overrides.emplace_back("MODULE_DIR", module_dir);
    auto env_storage = build_env_storage(overrides);
    auto envp = build_envp(env_storage);
    pid_t pid = spawn_process(kBusyboxPath, {kBusyboxPath, "sh", *script}, false, envp.data(), -1,
                              false, false, false);
    int status = wait_pid_status(pid);
    if (!wait_status_success(status))
        throw std::runtime_error("Metamodule mount script failed with status: " +
                                 format_wait_status(status));
    LOGI("Metamodule mount script executed successfully");
}

void post_fs_data_impl() {
    // Let the kernel verify this ncore image and authorize the manager package
    // before any module or app can run. Best effort.
    try {
        run_boot_scan();
    } catch (const std::exception &e) {
        LOGW("manager scan failed: %s", e.what());
    }

    set_umask(0);

    try {
        clear_all_temp_configs();
    } catch (const std::exception &e) {
        LOGW("clear temp configs failed: %s", e.what());
    }

    try {
        catch_bootlog("logcat", {"logcat", "-b", "all"});
    } catch (...) {
    }
    try {
        catch_bootlog("dmesg", {"dmesg", "-w", "-r"});
    } catch (...) {
    }

    if (has_magisk()) {
        LOGW("Magisk detected, skip post-fs-data!");
        return;
    }
    uint64_t n = antibrick_write_count(0, true);
    LOGI("anti brick count: %llu", static_cast<unsigned long long>(n));

    bool safe_mode = antibrick_check_count(3) || is_safe_mode();
    ScriptWait wait =
        ScriptWait::until(std::chrono::steady_clock::now() + kBootStageTimeout);

    if (safe_mode) {
        LOGW("safe mode, skip common post-fs-data.d scripts");
    } else {
        try {
            exec_common_scripts("post-fs-data.d", wait);
        } catch (const std::exception &e) {
            LOGW("exec common post-fs-data scripts failed: %s", e.what());
        }
    }

    const std::string module_dir = kModuleDir;

    try {
        ensure_binaries(true);
    } catch (const std::exception &e) {
        throw std::runtime_error(std::string("Failed to extract bin assets: ") + e.what());
    }

    clean_trash();

    if (safe_mode) {
        LOGW("safe mode, skip post-fs-data scripts and disable all modules!");
        try {
            disable_all_modules();
        } catch (const std::exception &e) {
            LOGW("disable all modules failed: %s", e.what());
        }
        return;
    }

    try {
        handle_updated_modules();
    } catch (const std::exception &e) {
        LOGW("handle updated modules failed: %s", e.what());
    }

    try {
        prune_modules();
    } catch (const std::exception &e) {
        LOGW("prune modules failed: %s", e.what());
    }

    try {
        regenerate_preinit();
    } catch (const std::exception &e) {
        LOGW("regenerate preinit failed: %s", e.what());
    }

    try {
        restorecon();
    } catch (const std::exception &e) {
        LOGW("restorecon failed: %s", e.what());
    }

    try {
        load_sepolicy_rule();
    } catch (const std::exception &) {
        LOGW("load sepolicy.rule failed");
    }

    // Execute metamodule post-fs-data script first (priority).
    try {
        metamodule_exec_stage_script("post-fs-data", wait);
    } catch (const std::exception &e) {
        LOGW("exec metamodule post-fs-data script failed: %s", e.what());
    }

    try {
        exec_stage_script("post-fs-data", wait);
    } catch (const std::exception &e) {
        LOGW("exec post-fs-data scripts failed: %s", e.what());
    }

    try {
        load_system_prop();
    } catch (const std::exception &e) {
        LOGW("load system.prop failed: %s", e.what());
    }

    try {
        metamodule_exec_mount_script(module_dir);
    } catch (const std::exception &e) {
        LOGW("execute metamodule mount failed: %s", e.what());
    }

    run_stage("post-mount", wait);

    if (chdir("/") != 0)
        throw std::runtime_error("failed to chdir to /: " + std::string(strerror(errno)));
}

void run_stage_impl(const std::string &stage, ScriptWait wait) {
    set_umask(0);

    if (has_magisk()) {
        LOGW("Magisk detected, skip %s", stage.c_str());
        return;
    }
    bool safe_mode = antibrick_check_count(3) || is_safe_mode();
    if (safe_mode) {
        LOGW("safe mode, skip %s scripts", stage.c_str());
        return;
    }

    try {
        exec_common_scripts(stage + ".d", wait);
    } catch (const std::exception &e) {
        LOGW("Failed to exec common %s scripts: %s", stage.c_str(), e.what());
    }

    // Execute metamodule stage script first (priority).
    try {
        metamodule_exec_stage_script(stage, wait);
    } catch (const std::exception &e) {
        LOGW("Failed to exec metamodule %s script: %s", stage.c_str(), e.what());
    }

    try {
        exec_stage_script(stage, wait);
    } catch (const std::exception &e) {
        LOGW("Failed to exec %s scripts: %s", stage.c_str(), e.what());
    }
}

} // namespace

uint64_t antibrick_write_count(uint64_t value, bool increment) {
    const std::string path = kAntibrickPath;
    std::string parent = dirname_of(path);
    if (!parent.empty() && !path_exists(parent)) {
        try {
            ensure_dir_exists(parent);
        } catch (...) {
        }
    }

    uint64_t new_value;
    if (increment) {
        uint64_t current = read_antibrick_count();
        new_value = current == UINT64_MAX ? current : current + 1;
    } else {
        new_value = value;
    }

    const std::string tmp = path + ".tmp";
    bool write_ok = false;
    int fd = open(tmp.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0666);
    if (fd >= 0) {
        std::string text = std::to_string(new_value);
        size_t off = 0;
        bool written = true;
        while (off < text.size()) {
            ssize_t n = write(fd, text.data() + off, text.size() - off);
            if (n < 0) {
                if (errno == EINTR)
                    continue;
                written = false;
                break;
            }
            off += static_cast<size_t>(n);
        }
        if (written && fsync(fd) == 0)
            write_ok = true;
        close(fd);
    }

    if (write_ok)
        (void)rename(tmp.c_str(), path.c_str());
    else
        (void)unlink(tmp.c_str());
    return new_value;
}

bool antibrick_check_count(uint64_t threshold) {
    return read_antibrick_count() >= threshold;
}

void antibrick_on_boot_completed() { remove_file_quiet(kAntibrickPath); }

void on_post_fs_data() { post_fs_data_impl(); }

void run_stage(const std::string &stage, ScriptWait wait) {
    try {
        run_stage_impl(stage, wait);
    } catch (const std::exception &e) {
        LOGE("run stage %s failed: %s", stage.c_str(), e.what());
    } catch (...) {
        LOGE("run stage %s failed: unknown error", stage.c_str());
    }
}

void on_services() {
    try {
        LOGI("on_services triggered!");
        run_stage("service", ScriptWait::no_wait());
    } catch (const std::exception &e) {
        LOGE("on_services failed: %s", e.what());
    } catch (...) {
        LOGE("on_services failed: unknown error");
    }
}

void on_boot_completed() {
    try {
        LOGI("on_boot_completed triggered!");
        try {
            preinit_on_boot_completed();
        } catch (const std::exception &e) {
            LOGW("preinit on_boot_completed failed: %s", e.what());
        }
        run_stage("boot-completed", ScriptWait::no_wait());
        antibrick_on_boot_completed();
        const int ret = kz_report_boot_complete();
        if (ret < 0)
            LOGW("report boot complete failed: %s", strerror(-ret));
    } catch (const std::exception &e) {
        LOGE("on_boot_completed failed: %s", e.what());
    } catch (...) {
        LOGE("on_boot_completed failed: unknown error");
    }
}

} // namespace nc
