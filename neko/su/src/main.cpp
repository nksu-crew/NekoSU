// SPDX-License-Identifier: GPL-3.0-or-later
#include "pty.h"

#include <errno.h>
#include <fcntl.h>
#include <grp.h>
#include <pwd.h>
#include <sys/mount.h>
#include <sys/prctl.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <linux/sched.h>
#include <limits.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <iostream>
#include <optional>
#include <sstream>
#include <string>
#include <vector>

namespace {
constexpr char kDefaultShell[] = "/system/bin/sh";
constexpr char kBinDir[] = "/data/adb/nksu/bin";
constexpr char kKsuRc[] = "/data/adb/nksu/.ksurc";
constexpr char kMemcgProperty[] = "/sys/property/ro.config.per_app_memcg";

struct Options {
    std::string shell = kDefaultShell;
    std::optional<std::string> command;
    std::optional<std::string> primary_group;
    std::vector<std::string> supplementary_groups;
    std::optional<std::string> context;
    std::vector<std::string> free;
    bool login = false;
    bool preserve_environment = false;
    bool mount_master = false;
    bool no_new_privs = false;
    bool no_pty = false;
    bool help = false;
    bool version = false;
    bool version_code = false;
};

void usage(const char *program) {
    std::printf("NekoSU\n\nUsage: %s [options] [-] [user [argument...]]\n"
                "  -c, --command COMMAND       pass COMMAND to the invoked shell\n"
                "  -h, --help                  display this help and exit\n"
                "  -l, --login                 pretend the shell is a login shell\n"
                "  -p, --preserve-environment  preserve the entire environment\n"
                "  -s, --shell SHELL           use SHELL instead of /system/bin/sh\n"
                "  -v, --version               display version number\n"
                "  -V                          display version code\n"
                "  -M, --mount-master          use the global mount namespace\n"
                "  -g, --group GROUP           specify the primary group\n"
                "  -G, --supp-group GROUP      specify a supplementary group\n"
                "      --no-new-privs          prevent privilege re-escalation\n"
                "      --no-pty                do not allocate a pseudo terminal\n"
                "  -Z, --context CONTEXT       specify the SELinux context\n",
                program ? program : "su");
}

bool starts_with(const std::string &value, const char *prefix) {
    return value.rfind(prefix, 0) == 0;
}

bool option_takes_value(const std::string &arg, const char *short_name,
                        const char *long_name) {
    return arg == short_name || arg == long_name;
}

bool parse_options(const std::vector<std::string> &args, Options *out,
                   std::string *error) {
    bool positional = false;
    for (size_t i = 1; i < args.size(); ++i) {
        std::string arg = args[i];
        if (arg == "--") {
            positional = true;
            continue;
        }
        if (positional || arg.empty() || arg[0] != '-') {
            out->free.push_back(arg);
            continue;
        }
        // Preserve the aliases accepted by the former Rust implementation.
        if (arg == "-cn") arg = "-z";
        if (arg == "-h" || arg == "--help") out->help = true;
        else if (arg == "-l" || arg == "--login") out->login = true;
        else if (arg == "-p" || arg == "--preserve-environment") out->preserve_environment = true;
        else if (arg == "-v" || arg == "--version") out->version = true;
        else if (arg == "-z") {
            if (++i >= args.size()) {
                *error = "missing argument for -z";
                return false;
            }
            out->context = args[i];
        }
        else if (arg == "-V") out->version_code = true;
        else if (arg == "-M" || arg == "--mount-master" || arg == "-mm" || arg == "-m") {
            out->mount_master = true;
        }
        else if (arg == "--no-new-privs") out->no_new_privs = true;
        else if (arg == "--no-pty") out->no_pty = true;
        else if (option_takes_value(arg, "-c", "--command") ||
                 option_takes_value(arg, "-s", "--shell") ||
                 option_takes_value(arg, "-g", "--group") ||
                 option_takes_value(arg, "-G", "--supp-group") ||
                 option_takes_value(arg, "-Z", "--context")) {
            if (++i >= args.size()) {
                *error = "missing argument for " + arg;
                return false;
            }
            const std::string &value = args[i];
            if (arg == "-c" || arg == "--command") out->command = value;
            else if (arg == "-s" || arg == "--shell") out->shell = value;
            else if (arg == "-g" || arg == "--group") out->primary_group = value;
            else if (arg == "-G" || arg == "--supp-group") out->supplementary_groups.push_back(value);
            else out->context = value;
        } else if (starts_with(arg, "--command=")) out->command = arg.substr(10);
        else if (starts_with(arg, "--shell=")) out->shell = arg.substr(8);
        else if (starts_with(arg, "--group=")) out->primary_group = arg.substr(8);
        else if (starts_with(arg, "--supp-group=")) out->supplementary_groups.push_back(arg.substr(13));
        else if (starts_with(arg, "--context=")) out->context = arg.substr(10);
        else if (arg.size() > 2 && arg[0] == '-' &&
                 (arg[1] == 's' || arg[1] == 'g' || arg[1] == 'G' || arg[1] == 'Z')) {
            const std::string value = arg.substr(2);
            if (arg[1] == 's') out->shell = value;
            else if (arg[1] == 'g') out->primary_group = value;
            else if (arg[1] == 'G') out->supplementary_groups.push_back(value);
            else out->context = value;
        } else {
            *error = "unknown option: " + arg;
            return false;
        }
    }
    return true;
}

bool parse_id(const std::string &text, gid_t *id) {
    if (text.empty()) return false;
    char *end = nullptr;
    errno = 0;
    unsigned long value = std::strtoul(text.c_str(), &end, 10);
    if (errno || !end || *end || value > static_cast<unsigned long>(static_cast<gid_t>(-1))) return false;
    *id = static_cast<gid_t>(value);
    return true;
}

bool resolve_uid(const std::string &name, uid_t *uid) {
    passwd *entry = getpwnam(name.c_str());
    if (entry) {
        *uid = entry->pw_uid;
        return true;
    }
    gid_t numeric;
    if (!parse_id(name, &numeric)) return false;
    *uid = static_cast<uid_t>(numeric);
    return true;
}

void set_env_for_uid(uid_t uid, const std::string &shell) {
    passwd *entry = getpwuid(uid);
    if (entry) {
        setenv("HOME", entry->pw_dir ? entry->pw_dir : "/", 1);
        setenv("USER", entry->pw_name ? entry->pw_name : "", 1);
        setenv("LOGNAME", entry->pw_name ? entry->pw_name : "", 1);
        setenv("SHELL", shell.c_str(), 1);
    }
}

void append_path(const char *path) {
    const char *current = getenv("PATH");
    std::string value = current ? current : "";
    if (!value.empty() && value.back() != ':') value += ':';
    value += path;
    setenv("PATH", value.c_str(), 1);
}

bool switch_mount_namespace() {
    int fd = open("/proc/1/ns/mnt", O_RDONLY | O_CLOEXEC);
    if (fd < 0) return false;
    int rc = static_cast<int>(syscall(__NR_setns, fd, CLONE_NEWNS));
    int saved = errno;
    close(fd);
    errno = saved;
    return rc == 0;
}

void move_cgroup(const char *group) {
    char path[PATH_MAX];
    std::snprintf(path, sizeof(path), "%s/cgroup.procs", group);
    int fd = open(path, O_WRONLY | O_APPEND | O_CLOEXEC);
    if (fd < 0) return;
    char pid[32];
    int length = std::snprintf(pid, sizeof(pid), "%ld", static_cast<long>(getpid()));
    (void)write(fd, pid, static_cast<size_t>(length));
    close(fd);
}

void switch_cgroups() {
    move_cgroup("/acct");
    move_cgroup("/dev/cg2_bpf");
    move_cgroup("/sys/fs/cgroup");
    // Avoid a bionic-only system-property dependency in the standalone binary.
    std::ifstream property(kMemcgProperty);
    std::string value;
    if (!property || !(property >> value) || value != "false") move_cgroup("/dev/memcg/apps");
}

int fail(const std::string &message) {
    std::fprintf(stderr, "su: %s: %s\n", message.c_str(), strerror(errno));
    return 1;
}

int run_su(int argc, char **argv) {
    std::vector<std::string> original;
    original.reserve(static_cast<size_t>(argc));
    for (int i = 0; i < argc; ++i) original.emplace_back(argv[i] ? argv[i] : "");
    const std::string program = original.empty() ? "su" : original[0];

    // Match the existing ncore su compatibility handling: `su /path cmd...`
    // selects an executable, while `su -c cmd...` folds the trailing command.
    std::optional<std::string> executable;
    std::optional<std::vector<std::string>> exec_args;
    size_t option_c = original.size();
    for (size_t i = 0; i < original.size(); ++i) if (original[i] == "-c") { option_c = i; break; }
    size_t first_non_option = original.size();
    for (size_t i = 0; i + 2 < original.size(); ++i) {
        const auto &a = original[i], &b = original[i + 1], &c = original[i + 2];
        const bool takes_arg = starts_with(a, "-g") || starts_with(a, "-G") || starts_with(a, "-s") ||
            starts_with(a, "-Z") || a == "--group" || a == "--supp-group" || a == "--shell" || a == "--context" ||
            starts_with(a, "--group=") || starts_with(a, "--supp-group=") || starts_with(a, "--shell=") || starts_with(a, "--context=");
        if (!b.empty() && b[0] != '-' && !c.empty() && c[0] != '-' && !takes_arg) {
            first_non_option = i + 1;
            break;
        }
    }

    std::vector<std::string> normalized;
    if (first_non_option < option_c) {
        executable = original[first_non_option + 1];
        exec_args.emplace();
        exec_args->insert(exec_args->end(), original.begin() + static_cast<ptrdiff_t>(first_non_option + 2), original.end());
        normalized.insert(normalized.end(), original.begin(), original.begin() + static_cast<ptrdiff_t>(first_non_option + 1));
    } else if (option_c < first_non_option) {
        normalized.insert(normalized.end(), original.begin(), original.begin() + static_cast<ptrdiff_t>(option_c));
        normalized.emplace_back("-c");
        std::string command;
        for (size_t i = option_c + 1; i < original.size(); ++i) {
            if (!command.empty()) command += ' ';
            command += original[i];
        }
        if (option_c + 1 < original.size()) normalized.push_back(command);
    } else {
        normalized = original;
    }

    Options opts;
    std::string error;
    if (!parse_options(normalized, &opts, &error)) {
        std::fprintf(stderr, "%s\n", error.c_str());
        usage(program.c_str());
        return 2;
    }
    if (opts.help) { usage(program.c_str()); return 0; }
    if (opts.version) { std::puts("NekoSU"); return 0; }
    if (opts.version_code) { std::puts("0"); return 0; }

    std::vector<gid_t> groups;
    for (const auto &group : opts.supplementary_groups) {
        gid_t id;
        if (!parse_id(group, &id)) {
            std::fprintf(stderr, "Invalid GID: %s\n", group.c_str());
            return 1;
        }
        groups.push_back(id);
    }
    std::optional<gid_t> gid;
    if (opts.primary_group) {
        gid_t id;
        if (!parse_id(*opts.primary_group, &id)) {
            std::fprintf(stderr, "Invalid GID: %s\n", opts.primary_group->c_str());
            return 1;
        }
        gid = id;
    }
    if (!gid && !groups.empty()) gid = groups.front();

    size_t free_index = 0;
    if (!opts.free.empty() && opts.free[0] == "-") {
        opts.login = true;
        ++free_index;
    }
    const bool identity_requested = free_index < opts.free.size() || gid.has_value() || !groups.empty();
    uid_t uid = getuid();
    if (free_index < opts.free.size() && !resolve_uid(opts.free[free_index], &uid)) {
        std::fprintf(stderr, "Unknown user: %s\n", opts.free[free_index].c_str());
        return 1;
    }
    gid_t target_gid = gid.value_or(static_cast<gid_t>(uid));

    const std::string target = executable.value_or(opts.shell);
    const char *arg0 = opts.login ? "-" : target.c_str();
    std::vector<std::string> child_args;
    child_args.push_back(arg0);
    if (free_index < opts.free.size() && !executable) {
        child_args.insert(child_args.end(), opts.free.begin() + static_cast<ptrdiff_t>(free_index + 1), opts.free.end());
    }
    if (exec_args) child_args.insert(child_args.end(), exec_args->begin(), exec_args->end());
    else if (opts.command) {
        child_args.emplace_back("-c");
        child_args.push_back(*opts.command);
    }
    std::vector<char *> child_argv;
    for (auto &item : child_args) child_argv.push_back(item.data());
    child_argv.push_back(nullptr);

    if (!opts.preserve_environment) set_env_for_uid(uid, opts.shell);
    append_path(kBinDir);
    if (access(kKsuRc, F_OK) == 0 && getenv("ENV") == nullptr) setenv("ENV", kKsuRc, 1);

    if (opts.no_new_privs && prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) != 0) return fail("set NO_NEW_PRIVS");
    umask(022);
    switch_cgroups();
    if (opts.mount_master) (void)switch_mount_namespace();
    if (!opts.no_pty && !prepare_pty()) std::fprintf(stderr, "su: failed to prepare pty, using caller terminal\n");

    if (identity_requested) {
        if (setgroups(groups.size(), groups.empty() ? nullptr : groups.data()) != 0) return fail("setgroups");
        if (setresgid(target_gid, target_gid, target_gid) != 0) return fail("setresgid");
        if (setresuid(uid, uid, uid) != 0) return fail("setresuid");
    }
    if (opts.context && !opts.context->empty()) {
        int fd = open("/proc/thread-self/attr/current", O_WRONLY | O_CLOEXEC);
        if (fd < 0) return fail("open SELinux context");
        ssize_t n = write(fd, opts.context->data(), opts.context->size());
        int saved = errno;
        close(fd);
        errno = saved;
        if (n != static_cast<ssize_t>(opts.context->size())) return fail("set SELinux context");
    }
    execvp(target.c_str(), child_argv.data());
    return fail("exec shell");
}
}  // namespace

int main(int argc, char **argv) { return run_su(argc, argv); }
