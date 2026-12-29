// SPDX-License-Identifier: GPL-3.0-or-later
#include "module.hpp"
#include "module_internal.hpp"

#include "assets.hpp"
#include "defs.hpp"
#include "log.hpp"
#include "preinit.hpp"
#include "resetprop.hpp"
#include "selinux.hpp"
#include "system_utils.hpp"
#include "util.hpp"

#include <algorithm>
#include <cerrno>
#include <chrono>
#include <cmath>
#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <filesystem>
#include <fcntl.h>
#include <iostream>
#include <map>
#include <optional>
#include <set>
#include <stdexcept>
#include <string>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>
#include <vector>

extern char **environ;

namespace nc {

namespace {

std::string canonicalize_path_checked(const std::string &path) {
    char *resolved = ::realpath(path.c_str(), nullptr);
    if (!resolved)
        throw std::runtime_error("canonicalize " + path + ": " + ::strerror(errno));
    std::string out(resolved);
    ::free(resolved);
    return out;
}

void remove_dir_all_checked(const std::string &path) {
    struct stat st{};
    if (::lstat(path.c_str(), &st) != 0) {
        throw std::runtime_error("Failed to remove " + path + ": " + ::strerror(errno));
    }
    if (!S_ISDIR(st.st_mode) && !S_ISLNK(st.st_mode)) {
        throw std::runtime_error("Failed to remove " + path + ": Not a directory");
    }
    std::error_code ec;
    std::filesystem::remove_all(path, ec);
    if (ec)
        throw std::runtime_error("Failed to remove " + path + ": " + ec.message());
}

void copy_file_simple(const std::string &from, const std::string &to) {
    int in = ::open(from.c_str(), O_RDONLY | O_CLOEXEC);
    if (in < 0)
        throw std::runtime_error("Failed to copy " + from + ": " + ::strerror(errno));
    struct stat st{};
    if (::fstat(in, &st) != 0) {
        int err = errno;
        ::close(in);
        throw std::runtime_error("Failed to copy " + from + ": " + ::strerror(err));
    }
    int out = ::open(to.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
    if (out < 0) {
        int err = errno;
        ::close(in);
        throw std::runtime_error("Failed to copy " + from + ": " + ::strerror(err));
    }
    char buf[16384];
    for (;;) {
        ssize_t n;
        do {
            n = ::read(in, buf, sizeof(buf));
        } while (n < 0 && errno == EINTR);
        if (n < 0) {
            int err = errno;
            ::close(in);
            ::close(out);
            throw std::runtime_error("Failed to copy " + from + ": " + ::strerror(err));
        }
        if (n == 0)
            break;
        ssize_t off = 0;
        while (off < n) {
            ssize_t w;
            do {
                w = ::write(out, buf + off, static_cast<size_t>(n - off));
            } while (w < 0 && errno == EINTR);
            if (w < 0) {
                int err = errno;
                ::close(in);
                ::close(out);
                throw std::runtime_error("Failed to copy " + from + ": " + ::strerror(err));
            }
            off += w;
        }
    }
    ::fchmod(out, static_cast<mode_t>(st.st_mode & 07777));
    ::close(in);
    ::close(out);
}

std::string format_humansize_decimal(uint64_t size) {
    static const char *units[] = {"B", "kB", "MB", "GB", "TB", "PB", "EB", "ZB", "YB"};
    double value = static_cast<double>(size);
    size_t unit = 0;
    while (value >= 1000.0 && unit < 8) {
        value /= 1000.0;
        unit++;
    }
    double int_part = 0.0;
    double frac = std::modf(value, &int_part);
    int places = (frac == 0.0) ? 0 : 2;
    char buf[64];
    std::snprintf(buf, sizeof(buf), "%.*f %s", places, value, units[unit]);
    return buf;
}

std::string bool_str(bool value) { return value ? "true" : "false"; }

class SigchldBlock {
public:
    sigset_t set{};
    sigset_t previous{};

    SigchldBlock() {
        sigemptyset(&set);
        sigaddset(&set, SIGCHLD);
        if (::sigprocmask(SIG_BLOCK, &set, &previous) != 0) {
            throw std::runtime_error(std::string("Failed to block SIGCHLD: ") + ::strerror(errno));
        }
    }

    ~SigchldBlock() {
        if (::sigprocmask(SIG_SETMASK, &previous, nullptr) != 0) {
            LOGW("Failed to restore signal mask: %s", ::strerror(errno));
        }
    }

    SigchldBlock(const SigchldBlock &) = delete;
    SigchldBlock &operator=(const SigchldBlock &) = delete;

    bool wait_until(pid_t pid, std::chrono::steady_clock::time_point deadline) {
        for (;;) {
            int status = 0;
            pid_t result = ::waitpid(pid, &status, WNOHANG);
            if (result == pid)
                return true;
            if (result < 0) {
                if (errno == EINTR)
                    continue;
                throw std::runtime_error(std::string("waitpid failed: ") + ::strerror(errno));
            }

            auto now = std::chrono::steady_clock::now();
            if (deadline <= now)
                return false;
            auto remaining = deadline - now;
            auto secs = std::chrono::duration_cast<std::chrono::seconds>(remaining);
            auto nsecs =
                std::chrono::duration_cast<std::chrono::nanoseconds>(remaining - secs).count();
            struct timespec timeout{};
            timeout.tv_sec = static_cast<time_t>(secs.count());
            timeout.tv_nsec = static_cast<long>(nsecs);
            if (::sigtimedwait(&set, nullptr, &timeout) < 0) {
                if (errno == EAGAIN)
                    return false;
                if (errno == EINTR)
                    continue;
                throw std::runtime_error(std::string("sigtimedwait failed: ") +
                                         ::strerror(errno));
            }
        }
    }
};

struct SpawnSpec {
    std::string program;
    std::vector<std::string> args;
    bool set_cwd = false;
    std::string cwd;
    std::vector<std::pair<std::string, std::string>> env_overrides;
    bool null_stdin = false;
    bool null_stdio_all = false;
    bool restore_sigmask = false;
    sigset_t child_sigmask{};
    bool script_pre_exec = false;
    bool ignore_sigpipe = false;
};

pid_t spawn_process(const SpawnSpec &spec) {
    std::vector<std::string> argv_strs;
    argv_strs.reserve(spec.args.size() + 1);
    argv_strs.push_back(spec.program);
    for (const auto &arg : spec.args)
        argv_strs.push_back(arg);
    std::vector<char *> argv;
    argv.reserve(argv_strs.size() + 1);
    for (auto &s : argv_strs)
        argv.push_back(const_cast<char *>(s.c_str()));
    argv.push_back(nullptr);

    std::map<std::string, std::string> env;
    for (char **entry = ::environ; entry && *entry; ++entry) {
        std::string e(*entry);
        size_t eq = e.find('=');
        if (eq == std::string::npos)
            env[e] = "";
        else
            env[e.substr(0, eq)] = e.substr(eq + 1);
    }
    for (const auto &kv : spec.env_overrides)
        env[kv.first] = kv.second;
    std::vector<std::string> env_strs;
    env_strs.reserve(env.size());
    for (const auto &kv : env)
        env_strs.push_back(kv.first + "=" + kv.second);
    std::vector<char *> envp;
    envp.reserve(env_strs.size() + 1);
    for (auto &s : env_strs)
        envp.push_back(const_cast<char *>(s.c_str()));
    envp.push_back(nullptr);

    if (spec.script_pre_exec)
        ensure_module_cgroup();

    int pipefd[2];
#ifdef O_CLOEXEC
    if (::pipe2(pipefd, O_CLOEXEC) != 0)
#else
    if (::pipe(pipefd) != 0)
#endif
        throw std::runtime_error(std::string("pipe failed: ") + ::strerror(errno));

    std::cout.flush();
    std::cerr.flush();

    pid_t pid = ::fork();
    if (pid < 0) {
        int err = errno;
        ::close(pipefd[0]);
        ::close(pipefd[1]);
        throw std::runtime_error(std::string("fork failed: ") + ::strerror(err));
    }
    if (pid == 0) {
        ::close(pipefd[0]);
        int child_err = 0;
        if (spec.restore_sigmask &&
            ::sigprocmask(SIG_SETMASK, &spec.child_sigmask, nullptr) != 0) {
            child_err = errno;
        }
        if (!child_err && spec.set_cwd && ::chdir(spec.cwd.c_str()) != 0)
            child_err = errno;
        if (!child_err && spec.script_pre_exec) {
            detach_process_group(true);
            switch_cgroups();
            enter_module_cgroup();
        }
        if (!child_err && spec.ignore_sigpipe)
            ::signal(SIGPIPE, SIG_IGN);
        if (!child_err && (spec.null_stdin || spec.null_stdio_all)) {
            int fd = ::open("/dev/null", O_RDONLY | O_CLOEXEC);
            if (fd < 0) {
                child_err = errno;
            } else {
                if (::dup2(fd, STDIN_FILENO) < 0)
                    child_err = errno;
                ::close(fd);
            }
        }
        if (!child_err && spec.null_stdio_all) {
            int fd = ::open("/dev/null", O_WRONLY | O_CLOEXEC);
            if (fd < 0) {
                child_err = errno;
            } else {
                if (::dup2(fd, STDOUT_FILENO) < 0)
                    child_err = errno;
                if (!child_err && ::dup2(fd, STDERR_FILENO) < 0)
                    child_err = errno;
                ::close(fd);
            }
        }
        if (!child_err) {
            ::execve(spec.program.c_str(), argv.data(), envp.data());
            child_err = errno;
        }
        ssize_t ignored = ::write(pipefd[1], &child_err, sizeof(child_err));
        (void)ignored;
        ::_exit(127);
    }

    ::close(pipefd[1]);
    int child_err = 0;
    char *err_buf = reinterpret_cast<char *>(&child_err);
    size_t got = 0;
    while (got < sizeof(child_err)) {
        ssize_t n = ::read(pipefd[0], err_buf + got, sizeof(child_err) - got);
        if (n < 0 && errno == EINTR)
            continue;
        if (n <= 0)
            break;
        got += static_cast<size_t>(n);
    }
    ::close(pipefd[0]);
    if (got > 0) {
        int status = 0;
        while (::waitpid(pid, &status, 0) < 0 && errno == EINTR) {
        }
        throw std::runtime_error("execve " + spec.program + ": " + ::strerror(child_err));
    }
    return pid;
}

void exec_script_impl(const std::string &path, ScriptWait wait, bool null_stdin,
                      bool ignore_sigpipe) {
    LOGI("exec %s", path.c_str());

    bool is_module_script = starts_with(path, kModuleDir);
    std::optional<std::string> module_id;
    if (is_module_script) {
        std::string rest = path.substr(std::strlen(kModuleDir));
        size_t i = 0;
        while (i < rest.size()) {
            while (i < rest.size() && rest[i] == '/')
                i++;
            size_t start = i;
            while (i < rest.size() && rest[i] != '/')
                i++;
            std::string part = rest.substr(start, i - start);
            if (part.empty() || part == ".")
                continue;
            module_id = part;
            break;
        }
    }

    std::optional<std::string> validated_module_id;
    if (module_id) {
        try {
            validate_module_id(*module_id);
            LOGD("Module ID extracted from script path: '%s'", module_id->c_str());
            validated_module_id = module_id;
        } catch (const std::exception &e) {
            LOGW("Invalid module ID '%s' extracted from script path '%s': %s",
                 module_id->c_str(), path.c_str(), e.what());
        }
    }
    if (is_module_script && !module_id) {
        LOGD("Failed to extract module_id from script path '%s'. Script will run without "
             "KSU_MODULE environment variable.",
             path.c_str());
    }

    SigchldBlock sigchld;
    sigset_t original_sigmask = sigchld.previous;

    SpawnSpec spec;
    spec.program = kSystemShellPath;
    spec.args = {path};
    spec.set_cwd = true;
    spec.cwd = dirname_of(path);
    spec.env_overrides = get_common_script_envs(validated_module_id);
    spec.null_stdin = null_stdin;
    spec.ignore_sigpipe = ignore_sigpipe;
    spec.restore_sigmask = true;
    spec.child_sigmask = original_sigmask;
    spec.script_pre_exec = true;

    try {
        switch (wait.kind) {
        case ScriptWait::Kind::NoWait: {
            spawn_process(spec);
            break;
        }
        case ScriptWait::Kind::Forever: {
            pid_t pid = spawn_process(spec);
            int status = 0;
            pid_t r;
            do {
                r = ::waitpid(pid, &status, 0);
            } while (r < 0 && errno == EINTR);
            if (r < 0)
                throw std::runtime_error(std::string("waitpid failed: ") + ::strerror(errno));
            break;
        }
        case ScriptWait::Kind::Until: {
            pid_t pid = spawn_process(spec);
            if (wait.deadline > std::chrono::steady_clock::now()) {
                if (!sigchld.wait_until(pid, wait.deadline))
                    LOGW("Timed out waiting for script: %s", path.c_str());
            }
            break;
        }
        }
    } catch (const std::exception &e) {
        throw std::runtime_error("Failed to exec " + path + ": " + e.what());
    }
}

void exec_install_script(const std::string &module_file, bool is_metamodule,
                         const std::string &module_id) {
    std::string realpath;
    try {
        realpath = canonicalize_path_checked(module_file);
    } catch (const std::exception &e) {
        throw std::runtime_error("realpath: " + module_file + " failed: " + e.what());
    }

    std::string installer_content(kAssetInstaller);
    std::string install_module_script =
        installer_content + "\n" + "install_module" + "\n" + "exit 0" + "\n";
    std::string install_script = metamodule::get_install_script(
        is_metamodule, installer_content, install_module_script);

    auto env = get_common_script_envs(module_id);
    env.emplace_back("OUTFD", "1");
    env.emplace_back("ZIPFILE", realpath);

    int status =
        run_command_status(kSystemShellPath, {"-c", install_script}, std::nullopt, env);
    if (!detail::status_success(status)) {
        throw std::runtime_error("Failed to install module script: " +
                                 detail::status_description(status));
    }
}

void ensure_boot_completed() {
    auto prop = getprop("sys.boot_completed");
    if (!prop || *prop != "1")
        throw std::runtime_error("Android is Booting!");
}

void foreach_active_module(
    const std::function<void(const std::string &path)> &callback) {
    foreach_module(ModuleType::Active, callback);
}

std::map<std::string, std::string> next_boot_modules() {
    std::map<std::string, std::optional<std::string>> modules;
    const char *src_dirs[] = {kModuleUpdateDir, kModuleDir};
    for (const char *src_dir : src_dirs) {
        std::vector<std::string> names;
        try {
            names = detail::list_dir_names(src_dir);
        } catch (const std::exception &) {
            continue;
        }
        for (const auto &name : names) {
            std::string module_path = path_join(src_dir, name);
            if (!is_dir(module_path))
                continue;
            if (detail::fs_exists(path_join(module_path, kDisableFileName)) ||
                detail::fs_exists(path_join(module_path, kRemoveFileName))) {
                modules[name] = std::nullopt;
                continue;
            }
            if (modules.find(name) == modules.end())
                modules[name] = module_path;
        }
    }
    std::map<std::string, std::string> result;
    for (auto &kv : modules) {
        if (kv.second)
            result[kv.first] = *kv.second;
    }
    return result;
}

void collect_rc_files(const std::string &dir, const std::optional<std::string> &mod_id,
                      std::string &out) {
    std::vector<std::string> names;
    try {
        names = detail::list_dir_names(dir);
    } catch (const std::exception &) {
        return;
    }
    std::sort(names.begin(), names.end());
    for (const auto &name : names) {
        std::string path = path_join(dir, name);
        struct stat st{};
        if (::lstat(path.c_str(), &st) != 0)
            continue;
        if (!S_ISREG(st.st_mode))
            continue;
        size_t dot = name.rfind('.');
        if (dot == std::string::npos || dot == 0 || name.substr(dot + 1) != "rc")
            continue;
        if (mod_id) {
            out += "# === from " + *mod_id + ":" + path + " ===\n";
        } else {
            if (!is_executable_file(path))
                continue;
            out += "# === from " + path + " ===\n";
        }
        std::vector<uint8_t> content;
        try {
            content = read_binary_file(path);
        } catch (const std::exception &e) {
            throw std::runtime_error("Failed to read rc " + path + ": " + e.what());
        }
        out.append(reinterpret_cast<const char *>(content.data()), content.size());
        out.push_back('\n');
    }
}

void regenerate_preinit_rc(const std::string &preinit_str,
                           const std::map<std::string, std::string> &modules,
                           const std::string &con) {
    try {
        ensure_dir_exists(preinit_str);
    } catch (const std::exception &e) {
        throw std::runtime_error("Failed to create " + preinit_str + ": " + e.what());
    }
    preinit_secure(preinit_str, 0755, con);

    std::string tmp_path = path_join(preinit_str, kModulesRcTmpFile);
    std::string out_path = path_join(preinit_str, kModulesRcFile);

    int fd = ::open(tmp_path.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0666);
    if (fd < 0) {
        throw std::runtime_error("Failed to create " + tmp_path + ": " + ::strerror(errno));
    }
    try {
        preinit_secure(tmp_path, 0644, con);

        std::string content;
        collect_rc_files(path_join(kAdbDir, "initrc.d"), std::nullopt, content);
        for (const auto &kv : modules)
            collect_rc_files(path_join(kv.second, kModuleInitRcDir), kv.first, content);

        const char *buf = content.data();
        size_t remaining = content.size();
        while (remaining > 0) {
            ssize_t n = ::write(fd, buf, remaining);
            if (n < 0 && errno == EINTR)
                continue;
            if (n <= 0) {
                int err = n < 0 ? errno : EIO;
                throw std::runtime_error(std::string("write failed: ") + ::strerror(err));
            }
            buf += n;
            remaining -= static_cast<size_t>(n);
        }
        if (::fsync(fd) != 0) {
            throw std::runtime_error(std::string("fsync failed: ") + ::strerror(errno));
        }
    } catch (...) {
        ::close(fd);
        throw;
    }
    ::close(fd);

    if (::rename(tmp_path.c_str(), out_path.c_str()) != 0) {
        throw std::runtime_error("Failed to rename " + tmp_path + " -> " + out_path + ": " +
                                 ::strerror(errno));
    }
    preinit_secure(out_path, 0644, con);
}

void mark_all_modules(const std::string &flag_file) {
    std::vector<std::string> names;
    try {
        names = detail::list_dir_names(kModuleDir);
    } catch (const std::exception &e) {
        throw std::runtime_error(std::string("Failed to read ") + kModuleDir + ": " + e.what());
    }
    for (const auto &name : names) {
        std::string path = path_join(kModuleDir, name);
        std::string flag = path_join(path, flag_file);
        try {
            ensure_file_exists(flag);
        } catch (const std::exception &e) {
            LOGW("Failed to mark module: %s: %s", path.c_str(), e.what());
        }
    }
}

} // namespace

void validate_module_id(const std::string &module_id) {
    auto is_alpha = [](unsigned char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    };
    auto is_alnum = [&](unsigned char c) { return is_alpha(c) || (c >= '0' && c <= '9'); };
    bool valid = module_id.size() >= 2 && is_alpha(static_cast<unsigned char>(module_id[0]));
    if (valid) {
        for (size_t i = 1; i < module_id.size(); i++) {
            unsigned char c = static_cast<unsigned char>(module_id[i]);
            if (!is_alnum(c) && c != '.' && c != '_' && c != '-') {
                valid = false;
                break;
            }
        }
    }
    if (!valid) {
        throw std::runtime_error("Invalid module ID: '" + module_id +
                                 "'. Must match /^[a-zA-Z][a-zA-Z0-9._-]+$/");
    }
}

std::vector<std::pair<std::string, std::string>>
get_common_script_envs(const std::optional<std::string> &module_id) {
    const char *path_env = ::getenv("PATH");
    std::string path_value = path_env ? std::string(path_env) : std::string();
    std::string bin_dir(kBinaryDir);
    while (!bin_dir.empty() && bin_dir.back() == '/')
        bin_dir.pop_back();

    std::vector<std::pair<std::string, std::string>> envs;
    envs.emplace_back("KSU", "true");
    envs.emplace_back("KSU_KERNEL_VER_CODE", "30000");
    envs.emplace_back("KSU_VER_CODE", std::to_string(version_code()));
    envs.emplace_back("KSU_VER", version_name());
    envs.emplace_back("KSU_UAPI_VER", std::to_string(kKernelSuUapiVersion));
    envs.emplace_back("KSU_RUNTIME_MODE", runtime_mode());
    const std::string system_path =
        "/system/bin:/system/xbin:/vendor/bin:/product/bin:/system_ext/bin";
    std::string script_path = system_path;
    if (!path_value.empty())
        script_path += ":" + path_value;
    script_path += ":" + bin_dir;
    envs.emplace_back("PATH", script_path);

    if (module_id) {
        try {
            validate_module_id(*module_id);
            envs.emplace_back("KSU_MODULE", *module_id);
        } catch (const std::exception &) {
            LOGE("Invalid module_id provided: %s", module_id->c_str());
        }
    }
    return envs;
}

void foreach_module(ModuleType type,
                    const std::function<void(const std::string &path)> &cb) {
    const char *modules_dir =
        type == ModuleType::Updated ? kModuleUpdateDir : kModuleDir;
    std::vector<std::string> names;
    try {
        names = detail::list_dir_names(modules_dir);
    } catch (const std::exception &e) {
        throw std::runtime_error(std::string("Failed to read ") + modules_dir + ": " + e.what());
    }
    for (const auto &name : names) {
        std::string path = path_join(modules_dir, name);
        if (!is_dir(path)) {
            LOGW("%s is not a directory, skip", path.c_str());
            continue;
        }
        if (type == ModuleType::Active &&
            detail::fs_exists(path_join(path, kDisableFileName))) {
            LOGI("%s is disabled, skip", path.c_str());
            continue;
        }
        if (type == ModuleType::Active &&
            detail::fs_exists(path_join(path, kRemoveFileName))) {
            LOGW("%s is removed, skip", path.c_str());
            continue;
        }
        cb(path);
    }
}

void load_sepolicy_rule() {
    foreach_active_module([&](const std::string &path) {
        std::string rule_file = path_join(path, "sepolicy.rule");
        if (!detail::fs_exists(rule_file))
            return;
        LOGI("load policy: %s", rule_file.c_str());
        try {
            sepolicy_apply_file(rule_file);
        } catch (const std::exception &) {
            LOGW("Failed to load sepolicy.rule for %s", rule_file.c_str());
        }
    });
}

void exec_script(const std::string &path, ScriptWait wait) {
    exec_script_impl(path, wait, false, false);
}

void exec_script_with_options(const std::string &path, ScriptWait wait, bool null_stdin,
                              bool ignore_sigpipe) {
    exec_script_impl(path, wait, null_stdin, ignore_sigpipe);
}

int run_command_status(const std::string &program, const std::vector<std::string> &args,
                       const std::optional<std::string> &cwd,
                       const std::vector<std::pair<std::string, std::string>> &env) {
    SpawnSpec spec;
    spec.program = program;
    spec.args = args;
    if (cwd) {
        spec.set_cwd = true;
        spec.cwd = *cwd;
    }
    spec.env_overrides = env;
    pid_t pid = spawn_process(spec);
    int status = 0;
    pid_t r;
    do {
        r = ::waitpid(pid, &status, 0);
    } while (r < 0 && errno == EINTR);
    if (r < 0)
        throw std::runtime_error(std::string("waitpid failed: ") + ::strerror(errno));
    return status;
}

void exec_stage_script(const std::string &stage, ScriptWait wait) {
    std::optional<std::string> metamodule_dir;
    auto meta_path = metamodule::get_metamodule_path();
    if (meta_path) {
        try {
            metamodule_dir = canonicalize_path_checked(*meta_path);
        } catch (const std::exception &) {
        }
    }

    foreach_active_module([&](const std::string &module) {
        if (metamodule_dir) {
            try {
                if (canonicalize_path_checked(module) == *metamodule_dir)
                    return;
            } catch (const std::exception &) {
            }
        }
        std::string script_path = path_join(module, stage + ".sh");
        if (!detail::fs_exists(script_path))
            return;
        exec_script(script_path, wait);
    });
}

void exec_common_scripts(const std::string &dir, ScriptWait wait) {
    std::string script_dir = path_join(kAdbDir, dir);
    if (!detail::fs_exists(script_dir)) {
        LOGI("%s not exists, skip", script_dir.c_str());
        return;
    }

    std::vector<std::string> names;
    try {
        names = detail::list_dir_names(script_dir);
    } catch (const std::exception &e) {
        throw std::runtime_error("Failed to read " + script_dir + ": " + e.what());
    }
    for (const auto &name : names) {
        std::string path = path_join(script_dir, name);
        if (!is_executable_file(path)) {
            LOGW("%s is not executable, skip", path.c_str());
            continue;
        }
        exec_script(path, wait);
    }
}

void load_system_prop() {
    foreach_active_module([&](const std::string &module) {
        std::string system_prop = path_join(module, "system.prop");
        if (!detail::fs_exists(system_prop))
            return;
        LOGI("load %s system.prop", module.c_str());
        load_system_prop_file(system_prop);
    });
}

void prune_modules() {
    foreach_module(ModuleType::All, [&](const std::string &module) {
        if (!detail::fs_exists(path_join(module, kRemoveFileName)))
            return;
        LOGI("remove module: %s", module.c_str());

        std::string module_id = basename_of(module);
        bool is_meta = false;
        try {
            auto props = read_module_prop(module);
            is_meta = metamodule::is_metamodule(props);
        } catch (const std::exception &) {
            is_meta = false;
        }

        if (is_meta) {
            LOGI("Removing metamodule symlink");
            try {
                metamodule::remove_symlink();
            } catch (const std::exception &e) {
                LOGW("Failed to remove metamodule symlink: %s", e.what());
            }
        } else {
            try {
                metamodule::exec_metauninstall_script(module_id);
            } catch (const std::exception &e) {
                LOGW("Failed to exec metamodule uninstall for %s: %s", module_id.c_str(),
                     e.what());
            }
        }

        std::string uninstaller = path_join(module, "uninstall.sh");
        if (detail::fs_exists(uninstaller)) {
            try {
                exec_script(uninstaller, ScriptWait::forever());
            } catch (const std::exception &e) {
                LOGW("Failed to exec uninstaller: %s", e.what());
            }
        }

        try {
            module_config::clear_module_configs(module_id);
        } catch (const std::exception &e) {
            LOGW("Failed to clear configs for %s: %s", module_id.c_str(), e.what());
        }

        try {
            remove_dir_all_checked(module);
        } catch (const std::exception &e) {
            LOGW("Failed to remove %s: %s", module.c_str(), e.what());
        }
    });

    std::vector<std::string> names;
    try {
        names = detail::list_dir_names(kModuleDir);
    } catch (const std::exception &e) {
        throw std::runtime_error(std::string("Failed to read ") + kModuleDir + ": " + e.what());
    }
    size_t remaining = 0;
    for (const auto &name : names) {
        if (detail::fs_exists(path_join(path_join(kModuleDir, name), "module.prop")))
            remaining++;
    }
    if (remaining == 0)
        LOGI("no remaining modules.");
}

std::string preinit_ksu_dir() {
    if (is_dir("/metadata/vold"))
        return kPreinitDirVold;
    if (is_dir("/metadata/watchdog"))
        return kPreinitDirWatchdog;
    return kPreinitDirDefault;
}

std::string preinit_con(const std::string &dir) {
    if (dir == kPreinitDirVold)
        return kVoldMetadataFileCon;
    return kMetadataFileCon;
}

void regenerate_preinit() {
    std::string preinit_str = preinit_ksu_dir();
    std::string con = preinit_con(preinit_str);
    std::vector<std::string> stale_strs;
    for (const char *candidate : {kPreinitDirVold, kPreinitDirWatchdog, kPreinitDirDefault}) {
        if (preinit_str != candidate)
            stale_strs.emplace_back(candidate);
    }
    auto modules = next_boot_modules();

    std::exception_ptr rc_error;
    try {
        regenerate_preinit_rc(preinit_str, modules, con);
    } catch (...) {
        rc_error = std::current_exception();
    }
    for (const auto &stale : stale_strs)
        remove_file_quiet(path_join(stale, kModulesRcFile));

    std::exception_ptr preinit_error;
    try {
        preinit_sync(preinit_str, stale_strs, modules, con);
    } catch (...) {
        preinit_error = std::current_exception();
    }
    if (rc_error)
        std::rethrow_exception(rc_error);
    if (preinit_error)
        std::rethrow_exception(preinit_error);
}

void handle_updated_modules() {
    foreach_module(ModuleType::Updated, [&](const std::string &updated_module) {
        if (!is_dir(updated_module))
            return;
        std::string name = basename_of(updated_module);
        if (name.empty())
            return;
        std::string module_dir = path_join(kModuleDir, name);
        bool disabled = false;
        bool removed = false;
        if (detail::fs_exists(module_dir)) {
            disabled = detail::fs_exists(path_join(module_dir, kDisableFileName));
            removed = detail::fs_exists(path_join(module_dir, kRemoveFileName));
            remove_dir_all_checked(module_dir);
        }
        if (::rename(updated_module.c_str(), module_dir.c_str()) != 0) {
            throw std::runtime_error("Failed to rename " + updated_module + " -> " + module_dir +
                                     ": " + ::strerror(errno));
        }
        if (removed) {
            std::string path = path_join(module_dir, kRemoveFileName);
            try {
                ensure_file_exists(path);
            } catch (const std::exception &e) {
                LOGW("Failed to create %s: %s", path.c_str(), e.what());
            }
        } else if (disabled) {
            std::string path = path_join(module_dir, kDisableFileName);
            try {
                ensure_file_exists(path);
            } catch (const std::exception &e) {
                LOGW("Failed to create %s: %s", path.c_str(), e.what());
            }
        }
    });
}

std::string install_module_to_system(const std::string &zip) {
    ensure_boot_completed();

    std::cout << kAssetBanner << '\n';

    try {
        ensure_toybox_link();
    } catch (const std::exception &e) {
        throw std::runtime_error("Failed to link system toybox: " + std::string(e.what()));
    }

    try {
        ensure_dir_exists(kWorkingDir);
    } catch (const std::exception &e) {
        throw std::runtime_error("Failed to create working dir: " + std::string(e.what()));
    }
    try {
        ensure_dir_exists(kBinaryDir);
    } catch (const std::exception &e) {
        throw std::runtime_error("Failed to create bin dir: " + std::string(e.what()));
    }

    std::string zip_path = zip;
    try {
        zip_path = canonicalize_path_checked(zip);
    } catch (const std::exception &e) {
        throw std::runtime_error(std::string("Failed to resolve zip: ") + e.what());
    }

    std::vector<uint8_t> buffer;
    try {
        buffer = zip_extract_file_to_memory(zip_path, "module.prop");
    } catch (const std::exception &e) {
        throw std::runtime_error(std::string("Failed to extract module.prop: ") + e.what());
    }

    std::map<std::string, std::string> module_prop;
    try {
        module_prop = parse_properties(
            std::string(reinterpret_cast<const char *>(buffer.data()), buffer.size()));
    } catch (const std::exception &e) {
        throw std::runtime_error(std::string("Failed to parse module.prop: ") + e.what());
    }
    for (const auto &kv : module_prop)
        LOGD("module.prop: %s=%s", kv.first.c_str(), kv.second.c_str());

    auto id_it = module_prop.find("id");
    if (id_it == module_prop.end())
        throw std::runtime_error("module id not found in module.prop!");
    std::string module_id = trim(id_it->second);

    try {
        validate_module_id(module_id);
    } catch (const std::exception &e) {
        throw std::runtime_error("Invalid module ID in module.prop: '" + module_id + "': " +
                                 e.what());
    }

    bool is_metamodule = metamodule::is_metamodule(module_prop);

    if (!is_metamodule) {
        auto safety = metamodule::check_install_safety();
        if (safety) {
            bool is_disabled = *safety;
            std::cout << "\n❌ Installation Blocked\n";
            std::cout << "┌────────────────────────────────\n";
            std::cout << "│ A metamodule with custom installer is active\n";
            std::cout << "│\n";
            if (is_disabled) {
                std::cout << "│ Current state: Disabled\n";
                std::cout << "│ Action required: Re-enable or uninstall it, then reboot\n";
            } else {
                std::cout << "│ Current state: Pending changes\n";
                std::cout << "│ Action required: Reboot to apply changes first\n";
            }
            std::cout << "└─────────────────────────────────\n\n";
            throw std::runtime_error("Metamodule installation blocked");
        }
    }

    std::string updated_dir = path_join(kModuleUpdateDir, module_id);

    if (is_metamodule) {
        LOGI("Installing metamodule: %s", module_id.c_str());
        if (metamodule::has_metamodule()) {
            auto existing_path = metamodule::get_metamodule_path();
            if (existing_path) {
                std::string existing_id = "unknown";
                try {
                    auto existing_props = read_module_prop(*existing_path);
                    auto it = existing_props.find("id");
                    if (it != existing_props.end())
                        existing_id = it->second;
                } catch (const std::exception &) {
                }
                if (existing_id != module_id) {
                    std::cout << "\n❌ Installation Failed\n";
                    std::cout << "┌────────────────────────────────\n";
                    std::cout << "│ A metamodule is already installed\n";
                    std::cout << "│   Current metamodule: " << existing_id << "\n";
                    std::cout << "│\n";
                    std::cout << "│ Only one metamodule can be active at a time.\n";
                    std::cout << "│\n";
                    std::cout << "│ To install this metamodule:\n";
                    std::cout << "│   1. Uninstall the current metamodule\n";
                    std::cout << "│   2. Reboot your device\n";
                    std::cout << "│   3. Install the new metamodule\n";
                    std::cout << "└─────────────────────────────────\n\n";
                    throw std::runtime_error("Cannot install multiple metamodules");
                }
            }
        }
    }

    uint64_t zip_size = zip_uncompressed_size(zip);
    std::string size_str = format_humansize_decimal(zip_size);
    LOGI("zip uncompressed size: %s", size_str.c_str());
    std::cout << "- Module size: " << size_str << "\n";

    ensure_dir_exists(kModuleUpdateDir);
    setsyscon(kModuleUpdateDir);

    std::cout << "- Installing to " << updated_dir << "\n";
    ensure_clean_dir(updated_dir);
    LOGI("target dir: %s", updated_dir.c_str());

    std::cout << "- Extracting module files\n";
    zip_extract_all(zip, updated_dir);
    remove_file_quiet(path_join(updated_dir, kHotInstallMarker));

    std::string module_system_dir = path_join(updated_dir, "system");
    if (detail::fs_exists(module_system_dir)) {
        if (::chmod(module_system_dir.c_str(), 0755) != 0) {
            throw std::runtime_error("Failed to set permissions on " + module_system_dir + ": " +
                                     ::strerror(errno));
        }
        restore_syscon(module_system_dir);
    }

    std::cout << "- Running module installer\n";
    exec_install_script(zip, is_metamodule, module_id);

    auto request = hot_install::take_request(updated_dir);
    if (request && hot_install::apply(module_id, is_metamodule, *request)) {
        std::cout << "- Module installed successfully, no reboot required!\n";
        LOGI("Module %s installed successfully!", module_id.c_str());
        return module_id;
    }

    std::string module_dir = path_join(kModuleDir, module_id);
    remove_file_quiet(path_join(module_dir, kHotInstallMarker));
    ensure_dir_exists(module_dir);
    copy_file_simple(path_join(updated_dir, "module.prop"),
                     path_join(module_dir, "module.prop"));
    ensure_file_exists(path_join(module_dir, kUpdateFileName));

    if (is_metamodule) {
        std::cout << "- Creating metamodule symlink\n";
        metamodule::ensure_symlink(module_dir);
    }

    std::cout << "- Module installed successfully!\n";
    LOGI("Module %s installed successfully!", module_id.c_str());
    return module_id;
}

void install_module(const std::string &zip) {
    std::string module_id;
    try {
        module_id = install_module_to_system(zip);
    } catch (const std::exception &e) {
        std::cout << "- Error: " << e.what() << "\n";
        throw;
    }
    try {
        regenerate_preinit();
    } catch (const std::exception &e) {
        LOGW("regenerate preinit failed: %s", e.what());
    }
    auto status = preinit_status_of(module_id);
    if (status && status->first != "ok") {
        std::cout << "! preinit will not take effect: " << status->first << " "
                  << status->second << "\n";
    }
}

void undo_uninstall_module(const std::string &id) {
    validate_module_id(id);

    std::string module_path = path_join(kModuleDir, id);
    if (!detail::fs_exists(module_path))
        throw std::runtime_error("Module " + id + " not found");

    std::string remove_file = path_join(module_path, kRemoveFileName);
    if (detail::fs_exists(remove_file)) {
        if (::unlink(remove_file.c_str()) != 0) {
            throw std::runtime_error("Failed to delete remove file for module '" + id + "': " +
                                     ::strerror(errno));
        }
        LOGI("Removed the remove mark for module %s", id.c_str());
    }

    try {
        regenerate_preinit();
    } catch (const std::exception &e) {
        LOGW("regenerate preinit failed: %s", e.what());
    }
}

void uninstall_module(const std::string &id) {
    validate_module_id(id);

    std::string module_path = path_join(kModuleDir, id);
    if (!detail::fs_exists(module_path))
        throw std::runtime_error("Module " + id + " not found");

    std::string remove_file = path_join(module_path, kRemoveFileName);
    int fd = ::open(remove_file.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0666);
    if (fd < 0) {
        throw std::runtime_error(std::string("Failed to create remove file: ") +
                                 ::strerror(errno));
    }
    ::close(fd);

    LOGI("Module %s marked for removal", id.c_str());

    try {
        regenerate_preinit();
    } catch (const std::exception &e) {
        LOGW("regenerate preinit failed: %s", e.what());
    }
}

void run_action(const std::string &id) {
    validate_module_id(id);
    std::string action_script_path = path_join(path_join(kModuleDir, id), kModuleActionSh);
    exec_script(action_script_path, ScriptWait::forever());
}

void enable_module(const std::string &id) {
    validate_module_id(id);

    std::string module_path = path_join(kModuleDir, id);
    if (!detail::fs_exists(module_path))
        throw std::runtime_error("Module " + id + " not found");

    std::string disable_path = path_join(module_path, kDisableFileName);
    if (detail::fs_exists(disable_path)) {
        if (::unlink(disable_path.c_str()) != 0) {
            throw std::runtime_error("Failed to remove disable file: " + disable_path + ": " +
                                     ::strerror(errno));
        }
        LOGI("Module %s enabled", id.c_str());
    }

    try {
        regenerate_preinit();
    } catch (const std::exception &e) {
        LOGW("regenerate preinit failed: %s", e.what());
    }
}

void disable_module(const std::string &id) {
    validate_module_id(id);

    std::string module_path = path_join(kModuleDir, id);
    if (!detail::fs_exists(module_path))
        throw std::runtime_error("Module " + id + " not found");

    std::string disable_path = path_join(module_path, kDisableFileName);
    ensure_file_exists(disable_path);

    LOGI("Module %s disabled", id.c_str());

    try {
        regenerate_preinit();
    } catch (const std::exception &e) {
        LOGW("regenerate preinit failed: %s", e.what());
    }
}

void disable_all_modules() {
    mark_all_modules(kDisableFileName);
    try {
        regenerate_preinit();
    } catch (const std::exception &e) {
        LOGW("regenerate preinit failed: %s", e.what());
    }
}

std::map<std::string, std::string> read_module_prop(const std::string &module_path) {
    std::string module_prop = path_join(module_path, "module.prop");
    if (!detail::fs_exists(module_prop))
        throw std::runtime_error("module.prop not found in " + module_path);

    std::string content;
    try {
        content = read_text_file(module_prop);
    } catch (const std::exception &e) {
        throw std::runtime_error("Failed to read module.prop: " + module_prop + ": " + e.what());
    }

    try {
        return parse_properties(content);
    } catch (const std::exception &e) {
        throw std::runtime_error("Failed to parse module.prop: " + module_prop + ": " + e.what());
    }
}

namespace {

void resolve_module_icon_path(std::map<std::string, std::string> &module_prop_map,
                              const std::string &key, const std::string &module_path) {
    auto it = module_prop_map.find(key);
    if (it == module_prop_map.end())
        return;
    std::string icon_value = trim(it->second);
    if (icon_value.empty())
        return;
    std::string id;
    auto id_it = module_prop_map.find("id");
    if (id_it != module_prop_map.end())
        id = id_it->second;

    if (!icon_value.empty() && icon_value[0] == '/') {
        LOGW("Rejected %s with absolute path for module %s: %s", key.c_str(), id.c_str(),
             icon_value.c_str());
        return;
    }
    bool has_parent = false;
    for (const auto &part : split(icon_value, '/')) {
        if (part == "..") {
            has_parent = true;
            break;
        }
    }
    if (has_parent) {
        LOGW("Rejected %s with parent traversal for module %s: %s", key.c_str(), id.c_str(),
             icon_value.c_str());
        return;
    }

    std::string candidate = path_join(module_path, icon_value);
    if (detail::fs_exists(candidate) && is_file(candidate)) {
        module_prop_map[key] = candidate;
    } else {
        LOGD("%s not found for module %s: %s", key.c_str(), id.c_str(), candidate.c_str());
    }
}

std::vector<std::map<std::string, std::string>> list_module(const std::string &path) {
    std::map<std::string, std::map<std::string, std::string>> all_configs;
    try {
        all_configs = module_config::get_all_module_configs();
    } catch (const std::exception &e) {
        LOGW("Failed to load module configs: %s", e.what());
    }
    auto preinit_states = preinit_module_states();

    std::vector<std::string> names;
    try {
        names = detail::list_dir_names(path);
    } catch (const std::exception &) {
        return {};
    }

    std::vector<std::map<std::string, std::string>> modules;
    for (const auto &name : names) {
        std::string module_path = path_join(path, name);
        LOGI("path: %s", module_path.c_str());
        if (!detail::fs_exists(path_join(module_path, "module.prop")))
            continue;

        std::map<std::string, std::string> module_prop_map;
        try {
            module_prop_map = read_module_prop(module_path);
        } catch (const std::exception &e) {
            LOGW("Failed to read module.prop for %s: %s", module_path.c_str(), e.what());
            continue;
        }

        auto id_it = module_prop_map.find("id");
        if (id_it == module_prop_map.end() || id_it->second.empty()) {
            LOGI("Use dir name as module id: %s", name.c_str());
            module_prop_map["id"] = name;
        }

        bool enabled = !detail::fs_exists(path_join(module_path, kDisableFileName));
        bool update = detail::fs_exists(path_join(module_path, kUpdateFileName));
        bool remove = detail::fs_exists(path_join(module_path, kRemoveFileName));
        bool web = detail::fs_exists(path_join(module_path, kModuleWebDir));
        bool action = detail::fs_exists(path_join(module_path, kModuleActionSh));
        bool need_mount = detail::fs_exists(path_join(module_path, "system")) &&
                          !detail::fs_exists(path_join(module_path, "skip_mount"));
        bool metamodule_flag = metamodule::is_metamodule(module_prop_map);
        bool skip_mount = detail::fs_exists(path_join(module_path, "skip_mount"));
        bool has_system = is_dir(path_join(module_path, "system"));

        module_prop_map["enabled"] = bool_str(enabled);
        module_prop_map["update"] = bool_str(update);
        module_prop_map["onupdate"] = bool_str(update);
        module_prop_map["remove"] = bool_str(remove);
        module_prop_map["web"] = bool_str(web);
        module_prop_map["action"] = bool_str(action);
        module_prop_map["mount"] = bool_str(need_mount);
        module_prop_map["hasWebUi"] = bool_str(web);
        module_prop_map["hasActionScript"] = bool_str(action);
        module_prop_map["hasSystem"] = bool_str(has_system);
        module_prop_map["skipMount"] = bool_str(skip_mount);
        module_prop_map["metamodule"] = bool_str(metamodule_flag);

        auto module_id = module_prop_map.find("id");
        if (module_id != module_prop_map.end()) {
            auto state_it = preinit_states.find(module_id->second);
            if (state_it != preinit_states.end())
                module_prop_map["preinit"] = state_it->second;
        }

        resolve_module_icon_path(module_prop_map, "actionIcon", module_path);
        resolve_module_icon_path(module_prop_map, "webuiIcon", module_path);

        if (module_id != module_prop_map.end()) {
            auto config_it = all_configs.find(module_id->second);
            if (config_it != all_configs.end()) {
                const auto &config = config_it->second;
                auto desc_it = config.find("override.description");
                if (desc_it != config.end())
                    module_prop_map["description"] = desc_it->second;

                std::vector<std::string> managed_features;
                for (const auto &kv : config) {
                    if (starts_with(kv.first, "manage.") &&
                        module_config::parse_bool_config(kv.second)) {
                        managed_features.push_back(kv.first.substr(7));
                    }
                }
                if (!managed_features.empty())
                    module_prop_map["managedFeatures"] = join(managed_features, ",");
            }
        }

        modules.push_back(std::move(module_prop_map));
    }
    return modules;
}

bool is_bool_module_key(const std::string &key) {
    static const char *keys[] = {"enabled",  "update",          "onupdate",
                                 "remove",   "web",             "action",
                                 "mount",    "hasWebUi",        "hasActionScript",
                                 "hasSystem", "skipMount",      "metamodule"};
    for (const char *k : keys) {
        if (key == k)
            return true;
    }
    return false;
}

} // namespace

void list_modules() {
    auto modules = list_module(kModuleDir);
    std::string out;
    if (modules.empty()) {
        out = "[]\n";
    } else {
        out += "[\n";
        for (size_t i = 0; i < modules.size(); i++) {
            out += "  {\n";
            const auto &module = modules[i];
            size_t j = 0;
            for (const auto &kv : module) {
                out += "    " + json_escape(kv.first) + ": ";
                if (is_bool_module_key(kv.first))
                    out += kv.second == "true" ? "true" : "false";
                else
                    out += json_escape(kv.second);
                if (++j < module.size())
                    out += ",";
                out += "\n";
            }
            out += "  }";
            if (i + 1 < modules.size())
                out += ",";
            out += "\n";
        }
        out += "]\n";
    }
    std::cout << out;
    std::cout.flush();
}

} // namespace nc
