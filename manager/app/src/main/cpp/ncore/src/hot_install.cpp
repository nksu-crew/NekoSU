// SPDX-License-Identifier: GPL-3.0-or-later
#include "module_internal.hpp"

#include "defs.hpp"
#include "log.hpp"
#include "selinux.hpp"
#include "system_utils.hpp"
#include "util.hpp"

#include <cerrno>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <fcntl.h>
#include <filesystem>
#include <iostream>
#include <optional>
#include <stdexcept>
#include <string>
#include <system_error>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>
#include <vector>

namespace nc {
namespace hot_install {

namespace {

std::string canonicalize_path(const std::string &path) {
    char *resolved = ::realpath(path.c_str(), nullptr);
    if (!resolved)
        throw std::runtime_error("canonicalize " + path + ": " + ::strerror(errno));
    std::string out(resolved);
    ::free(resolved);
    return out;
}

bool path_is_within(const std::string &path, const std::string &base) {
    if (base == "/")
        return !path.empty() && path[0] == '/';
    if (path == base)
        return true;
    return path.size() > base.size() && starts_with(path, base) && path[base.size()] == '/';
}

std::optional<std::string> parse_relative_script(const std::string &script) {
    if (script.empty() || script[0] == '/')
        return std::nullopt;

    std::vector<std::string> parts;
    size_t i = 0;
    while (i < script.size()) {
        while (i < script.size() && script[i] == '/')
            i++;
        size_t start = i;
        while (i < script.size() && script[i] != '/')
            i++;
        std::string part = script.substr(start, i - start);
        if (part.empty() || part == ".")
            continue;
        if (part == "..")
            return std::nullopt;
        parts.push_back(std::move(part));
    }
    if (parts.empty())
        return std::nullopt;
    return join(parts, "/");
}

std::optional<std::string> check_run_script(const std::string &staged_dir,
                                            const std::string &script) {
    auto relative = parse_relative_script(script);
    if (!relative)
        throw std::runtime_error("invalid MODULE_HOT_RUN_SCRIPT '" + script + "'");

    std::string path = path_join(staged_dir, *relative);
    struct stat st{};
    if (::lstat(path.c_str(), &st) != 0) {
        std::cout << "! MODULE_HOT_RUN_SCRIPT '" << script << "' not found, skipping it\n";
        return std::nullopt;
    }

    std::string resolved = canonicalize_path(path);
    std::string base = canonicalize_path(staged_dir);
    if (!is_file(resolved) || !path_is_within(resolved, base)) {
        throw std::runtime_error("MODULE_HOT_RUN_SCRIPT '" + script +
                                 "' is not a file inside the module");
    }
    return relative;
}

std::optional<std::string> check(const std::string &module_id, bool is_metamodule,
                                 const Request &request) {
    if (is_metamodule)
        throw std::runtime_error("metamodules are always applied at boot");
    if (is_safe_mode())
        throw std::runtime_error("modules are disabled in safe mode");
    if (!request.run_script)
        return std::nullopt;
    return check_run_script(path_join(kModuleUpdateDir, module_id), *request.run_script);
}

std::string trash_path(const std::string &module_id) {
    ensure_dir_exists(kHotInstallTrashDir);
    struct timespec ts{};
    unsigned long long nanos = 0;
    if (::clock_gettime(CLOCK_REALTIME, &ts) == 0) {
        nanos = static_cast<unsigned long long>(ts.tv_sec) * 1000000000ULL +
                static_cast<unsigned long long>(ts.tv_nsec);
    }
    return path_join(kHotInstallTrashDir, module_id + "." + std::to_string(nanos));
}

} // namespace

void swap(const std::string &module_id) {
    const auto staged = path_join(kModuleUpdateDir, module_id);
    const auto live = path_join(kModuleDir, module_id);

    // Only the old live tree may carry the pending update marker. After an
    // interrupted exchange the next boot must never swap the old tree back.
    std::filesystem::remove(path_join(staged, kUpdateFileName));
    if (!std::filesystem::exists(live)) {
        std::filesystem::rename(staged, live);
        return;
    }

    const auto trash = trash_path(module_id);
    if (::syscall(SYS_renameat2, AT_FDCWD, staged.c_str(), AT_FDCWD, live.c_str(),
                  RENAME_EXCHANGE) != 0)
        throw std::system_error(errno, std::generic_category(), "exchange module " + module_id);

    // The exchange committed the update. Cleanup failure cannot roll it back.
    if (::rename(staged.c_str(), trash.c_str()) != 0)
        LOGW("Failed to move old module %s to trash: %s", staged.c_str(), ::strerror(errno));
}

namespace {

void remove_dir_all_checked(const std::string &path) {
    std::error_code ec;
    std::filesystem::remove_all(path, ec);
    if (ec)
        throw std::runtime_error("Failed to clean " + path + ": " + ec.message());
}

} // namespace

std::optional<Request> take_request(const std::string &staged_dir) {
    std::string marker = path_join(staged_dir, kHotInstallMarker);
    std::string content;
    try {
        content = read_text_file(marker);
    } catch (const std::exception &) {
        return std::nullopt;
    }
    if (::unlink(marker.c_str()) != 0) {
        LOGW("Failed to remove %s: %s", marker.c_str(), ::strerror(errno));
    }
    std::string script = trim(content);
    Request request;
    if (!script.empty())
        request.run_script = script;
    return request;
}

bool apply(const std::string &module_id, bool is_metamodule, const Request &request) {
    std::cout << "- Hot install requested\n";

    std::optional<std::string> run_script;
    try {
        run_script = check(module_id, is_metamodule, request);
    } catch (const std::exception &e) {
        std::cout << "- Hot install skipped: " << e.what() << "\n";
        std::cout << "- Reboot to apply the module\n";
        return false;
    }
    swap(module_id);
    LOGI("Module %s hot installed", module_id.c_str());

    const std::string live_dir = path_join(kModuleDir, module_id);

    std::string rule_file = path_join(live_dir, "sepolicy.rule");
    if (detail::fs_exists(rule_file)) {
        try {
            sepolicy_apply_file(rule_file);
        } catch (const std::exception &) {
            std::cout << "! Failed to apply sepolicy.rule\n";
        }
    }

    if (!detail::fs_exists(path_join(live_dir, "skip_mount"))) {
        const char *partitions[] = {"system", "vendor", "product", "system_ext", "odm"};
        bool has_partition = false;
        for (const char *partition : partitions) {
            if (is_dir(path_join(live_dir, partition))) {
                has_partition = true;
                break;
            }
        }
        if (has_partition)
            std::cout << "- Note: partition files are mounted on the next boot\n";
    }

    if (is_dir(path_join(live_dir, kModulePreinitDir)))
        std::cout << "- Note: preinit actions run from the next boot\n";

    if (run_script) {
        try {
            switch_mnt_ns(1);
        } catch (const std::exception &e) {
            LOGW("Failed to switch to init mount namespace: %s", e.what());
        }
        std::cout << "- Running " << *run_script << "\n";
        auto deadline = std::chrono::steady_clock::now() + kHotInstallScriptTimeout;
        try {
            exec_script_with_options(path_join(live_dir, *run_script), ScriptWait::until(deadline),
                                     true, true);
        } catch (const std::exception &e) {
            std::cout << "! " << e.what() << "\n";
        }
    }

    return true;
}

void clean_trash() {
    const std::string trash = kHotInstallTrashDir;
    if (!detail::fs_exists(trash))
        return;

    const std::string old = path_join(kWorkingDir, "hot_install_trash.old");
    if (detail::fs_exists(old)) {
        try {
            remove_dir_all_checked(old);
        } catch (const std::exception &e) {
            LOGW("Failed to clean %s: %s", old.c_str(), e.what());
        }
    }

    if (::rename(trash.c_str(), old.c_str()) != 0) {
        LOGW("Failed to move %s: %s", trash.c_str(), ::strerror(errno));
        return;
    }

    std::cout.flush();
    pid_t pid = ::fork();
    if (pid < 0) {
        LOGW("Failed to spawn trash removal: %s", ::strerror(errno));
        try {
            remove_dir_all_checked(old);
        } catch (const std::exception &e) {
            LOGW("Failed to clean %s: %s", old.c_str(), e.what());
        }
        return;
    }
    if (pid == 0) {
        int fd = ::open("/dev/null", O_RDWR | O_CLOEXEC);
        if (fd >= 0) {
            ::dup2(fd, STDIN_FILENO);
            ::dup2(fd, STDOUT_FILENO);
            ::dup2(fd, STDERR_FILENO);
            if (fd > STDERR_FILENO)
                ::close(fd);
        }
        ::execl(kToyboxPath, kToyboxPath, "rm", "-rf", old.c_str(),
                static_cast<char *>(nullptr));
        ::_exit(127);
    }
}

} // namespace hot_install
} // namespace nc
