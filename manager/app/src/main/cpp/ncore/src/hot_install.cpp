// SPDX-License-Identifier: GPL-3.0-or-later
#include "module_internal.hpp"

#include "defs.hpp"
#include "log.hpp"
#include "selinux.hpp"
#include "system_utils.hpp"
#include "util.hpp"

#include <cerrno>
#include <chrono>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <fcntl.h>
#include <filesystem>
#include <iostream>
#include <optional>
#include <stdexcept>
#include <string>
#include <sys/stat.h>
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

std::string stash(const std::string &live_dir, const std::string &module_id) {
    ensure_dir_exists(kHotInstallTrashDir);
    struct timespec ts{};
    unsigned long long nanos = 0;
    if (::clock_gettime(CLOCK_REALTIME, &ts) == 0) {
        nanos = static_cast<unsigned long long>(ts.tv_sec) * 1000000000ULL +
                static_cast<unsigned long long>(ts.tv_nsec);
    }
    std::string target =
        path_join(kHotInstallTrashDir, module_id + "." + std::to_string(nanos));
    if (::rename(live_dir.c_str(), target.c_str()) != 0) {
        throw std::runtime_error("Failed to move " + live_dir + ": " + ::strerror(errno));
    }
    return target;
}

void swap(const std::string &module_id) {
    std::string staged_dir = path_join(kModuleUpdateDir, module_id);
    std::string live_dir = path_join(kModuleDir, module_id);

    std::optional<std::string> stashed;
    if (detail::fs_exists(live_dir))
        stashed = stash(live_dir, module_id);

    if (::rename(staged_dir.c_str(), live_dir.c_str()) != 0) {
        int saved = errno;
        if (stashed) {
            if (::rename(stashed->c_str(), live_dir.c_str()) != 0) {
                LOGW("Failed to restore %s: %s", live_dir.c_str(), ::strerror(errno));
            }
        }
        throw std::runtime_error("Failed to move " + staged_dir + ": " + ::strerror(saved));
    }
}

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
        swap(module_id);
    } catch (const std::exception &e) {
        std::cout << "- Hot install skipped: " << e.what() << "\n";
        std::cout << "- Reboot to apply the module\n";
        return false;
    }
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
