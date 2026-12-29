// SPDX-License-Identifier: GPL-3.0-or-later
#include "module_internal.hpp"

#include "defs.hpp"
#include "log.hpp"
#include "util.hpp"

#include <cerrno>
#include <cstring>
#include <filesystem>
#include <stdexcept>
#include <string>
#include <vector>

#include <unistd.h>

namespace nc {
namespace metamodule {

namespace {

std::string trim_trailing_slash(std::string path) {
    while (!path.empty() && path.back() == '/')
        path.pop_back();
    return path;
}

std::string read_link(const std::string &path) {
    std::vector<char> buf(256);
    for (;;) {
        ssize_t n = ::readlink(path.c_str(), buf.data(), buf.size());
        if (n < 0)
            throw std::runtime_error("readlink " + path + ": " + ::strerror(errno));
        if (static_cast<size_t>(n) < buf.size())
            return std::string(buf.data(), static_cast<size_t>(n));
        buf.resize(buf.size() * 2);
    }
}

std::optional<std::string> check_metamodule_script(const std::string &script_name) {
    auto metamodule_path = get_metamodule_path();
    if (!metamodule_path)
        return std::nullopt;

    if (detail::fs_exists(path_join(*metamodule_path, kDisableFileName))) {
        LOGI("Metamodule is disabled, skipping %s", script_name.c_str());
        return std::nullopt;
    }

    std::string script_path = path_join(*metamodule_path, script_name);
    if (!detail::fs_exists(script_path))
        return std::nullopt;
    return script_path;
}

} // namespace

bool is_metamodule(const std::map<std::string, std::string> &props) {
    auto it = props.find("metamodule");
    if (it == props.end())
        return false;
    std::string trimmed = trim(it->second);
    return trimmed == "1" || to_lower(trimmed) == "true";
}

std::optional<std::string> get_metamodule_path() {
    const std::string link_path = trim_trailing_slash(kMetamoduleDir);

    if (detail::fs_is_symlink(link_path)) {
        try {
            std::string target = read_link(link_path);
            std::string resolved;
            if (!target.empty() && target[0] == '/') {
                resolved = target;
            } else {
                resolved = path_join(dirname_of(link_path), target);
            }
            if (detail::fs_exists(resolved) && is_dir(resolved))
                return resolved;
            LOGW("Metamodule symlink points to non-existent path: %s", resolved.c_str());
        } catch (const std::exception &e) {
            LOGW("Failed to read metamodule symlink: %s", e.what());
        }
    }

    std::optional<std::string> result;
    try {
        foreach_module(ModuleType::All, [&](const std::string &module_path) {
            try {
                auto props = read_module_prop(module_path);
                if (is_metamodule(props)) {
                    LOGI("Found metamodule in modules directory: %s", module_path.c_str());
                    result = module_path;
                }
            } catch (const std::exception &) {
                // Ignore modules without a readable module.prop.
            }
        });
    } catch (const std::exception &) {
        // foreach_module failure is ignored, matching `let _ = foreach_module(...)`.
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

bool has_metamodule() { return get_metamodule_path().has_value(); }

std::optional<bool> check_install_safety() {
    auto metamodule_path = get_metamodule_path();
    if (!metamodule_path)
        return std::nullopt;

    bool has_metainstall =
        detail::fs_exists(path_join(*metamodule_path, kMetamoduleMetaInstallScript));
    if (!has_metainstall) {
        std::string module_id = basename_of(*metamodule_path);
        if (!module_id.empty()) {
            has_metainstall = detail::fs_exists(
                path_join(path_join(kModuleUpdateDir, module_id), kMetamoduleMetaInstallScript));
        }
    }
    if (!has_metainstall)
        return std::nullopt;

    bool has_update = detail::fs_exists(path_join(*metamodule_path, kUpdateFileName));
    bool has_remove = detail::fs_exists(path_join(*metamodule_path, kRemoveFileName));
    bool has_disable = detail::fs_exists(path_join(*metamodule_path, kDisableFileName));

    if (!has_update && !has_remove && !has_disable)
        return std::nullopt;

    return std::optional<bool>(has_disable && !has_update && !has_remove);
}

void ensure_symlink(const std::string &module_path) {
    const std::string symlink_path = trim_trailing_slash(kMetamoduleDir);

    LOGI("Creating metamodule symlink: %s -> %s", symlink_path.c_str(), module_path.c_str());

    if (detail::fs_exists(symlink_path) || detail::fs_is_symlink(symlink_path)) {
        LOGI("Removing old metamodule symlink/path");
        if (detail::fs_is_symlink(symlink_path)) {
            if (::unlink(symlink_path.c_str()) != 0) {
                throw std::runtime_error("Failed to remove old symlink: " +
                                         std::string(::strerror(errno)));
            }
        } else {
            if (!is_dir(symlink_path)) {
                throw std::runtime_error("Failed to remove old directory: Not a directory");
            }
            std::error_code ec;
            std::filesystem::remove_all(symlink_path, ec);
            if (ec) {
                throw std::runtime_error("Failed to remove old directory: " + ec.message());
            }
        }
    }

    if (::symlink(module_path.c_str(), symlink_path.c_str()) != 0) {
        throw std::runtime_error("Failed to create symlink to " + module_path + ": " +
                                 ::strerror(errno));
    }
    LOGI("Metamodule symlink created successfully");
}

void remove_symlink() {
    const std::string symlink_path = trim_trailing_slash(kMetamoduleDir);
    if (!detail::fs_is_symlink(symlink_path))
        return;
    if (::unlink(symlink_path.c_str()) != 0) {
        throw std::runtime_error("Failed to remove metamodule symlink: " +
                                 std::string(::strerror(errno)));
    }
    LOGI("Metamodule symlink removed");
}

std::string get_install_script(bool is_metamodule, const std::string &installer_content,
                               const std::string &install_module_script) {
    if (is_metamodule) {
        LOGI("Installing metamodule, using default installer");
        return install_module_script;
    }
    auto metamodule_path = get_metamodule_path();
    if (!metamodule_path) {
        LOGI("No metamodule found, using default installer");
        return install_module_script;
    }
    if (detail::fs_exists(path_join(*metamodule_path, kDisableFileName))) {
        LOGI("Metamodule is disabled, using default installer");
        return install_module_script;
    }
    std::string metainstall_path = path_join(*metamodule_path, kMetamoduleMetaInstallScript);
    if (!detail::fs_exists(metainstall_path)) {
        LOGI("Metamodule exists but has no metainstall.sh, using default installer");
        return install_module_script;
    }

    LOGI("Using metainstall.sh from metamodule");
    std::string metamodule_content;
    try {
        metamodule_content = read_text_file(metainstall_path);
    } catch (const std::exception &e) {
        throw std::runtime_error("Failed to read metamodule metainstall.sh: " +
                                 std::string(e.what()));
    }
    return installer_content + "\n" + metamodule_content + "\nexit 0\n";
}

void exec_metauninstall_script(const std::string &module_id) {
    auto metauninstall_path = check_metamodule_script(kMetamoduleMetaUninstallScript);
    if (!metauninstall_path)
        return;

    LOGI("Executing metamodule metauninstall.sh for module: %s", module_id.c_str());

    auto envs = get_common_script_envs(get_metamodule_id());
    envs.emplace_back("MODULE_ID", module_id);

    int status = run_command_status(kSystemShellPath, {*metauninstall_path},
                                    dirname_of(*metauninstall_path), envs);
    if (!detail::status_success(status)) {
        throw std::runtime_error("Metamodule metauninstall.sh failed for module " + module_id +
                                 ": " + detail::status_description(status));
    }
    LOGI("Metamodule metauninstall.sh executed successfully for %s", module_id.c_str());
}

void exec_mount_script(const std::string &module_dir) {
    auto mount_script = check_metamodule_script(kMetamoduleMountScript);
    if (!mount_script)
        return;

    LOGI("Executing mount script for metamodule");

    auto envs = get_common_script_envs(get_metamodule_id());
    envs.emplace_back("MODULE_DIR", module_dir);

    int status = run_command_status(kSystemShellPath, {*mount_script}, std::nullopt, envs);
    if (!detail::status_success(status)) {
        throw std::runtime_error("Metamodule mount script failed with status: " +
                                 detail::status_description(status));
    }
    LOGI("Metamodule mount script executed successfully");
}

void exec_stage_script(const std::string &stage, ScriptWait wait) {
    auto script_path = check_metamodule_script(stage + ".sh");
    if (!script_path)
        return;

    LOGI("Executing metamodule %s.sh", stage.c_str());
    exec_script(*script_path, wait);
    LOGI("Metamodule %s.sh executed successfully", stage.c_str());
}

} // namespace metamodule
} // namespace nc
