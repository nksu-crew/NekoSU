// SPDX-License-Identifier: GPL-3.0-or-later
// Standalone C++17 PTY relay for su (Android bionic/POSIX).
#include "pty.h"

#include <errno.h>
#include <fcntl.h>
#include <pty.h>
#include <signal.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mount.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

#include <chrono>
#include <cstdio>
#include <string>
#include <thread>

#include <pthread.h>

namespace {
constexpr char kMountSource[] = "nksu_pts";
constexpr char kPtsPath[] = "/dev/pts";
constexpr unsigned long kTiocgptn = 0x80045430UL;

struct Tty {
    bool input;
    bool output;
    bool error;
};

bool pts_is_ours() {
    FILE* file = fopen("/proc/self/mountinfo", "re");
    if (file == nullptr) return false;
    char* line = nullptr;
    size_t capacity = 0;
    bool found = false;
    while (getline(&line, &capacity, file) >= 0) {
        if (strstr(line, " /dev/pts ") != nullptr && strstr(line, kMountSource) != nullptr) {
            found = true;
            break;
        }
    }
    free(line);
    fclose(file);
    return found;
}

bool in_global_mount_ns() {
    // Compare namespace symlinks by their kernel-provided inode identities.
    struct stat current {}, init {};
    if (stat("/proc/self/ns/mnt", &current) != 0 || stat("/proc/1/ns/mnt", &init) != 0) {
        // If unknown, fail safe: never mount over a possibly global /dev/pts.
        return true;
    }
    return current.st_dev == init.st_dev && current.st_ino == init.st_ino;
}

bool mount_devpts() {
    if (mkdir(kPtsPath, 0755) != 0 && errno != EEXIST) return false;
    return mount(kMountSource, kPtsPath, "devpts", MS_NOSUID | MS_NOEXEC,
                 "newinstance,ptmxmode=0666") == 0;
}

void cleanup_pts_overlay() {
    while (pts_is_ours()) {
        if (umount2(kPtsPath, MNT_DETACH) != 0) return;
    }
}

bool open_global_pty(int* master, int* slave) {
    *master = -1;
    *slave = -1;
    return openpty(master, slave, nullptr, nullptr, nullptr) == 0;
}

bool open_private_pts_pty(int* master, int* slave) {
    if (!pts_is_ours() && !mount_devpts() && !pts_is_ours()) return false;

    int m = open("/dev/pts/ptmx", O_RDWR | O_NOCTTY | O_CLOEXEC);
    if (m < 0) return false;
    if (grantpt(m) != 0 || unlockpt(m) != 0) {
        close(m);
        return false;
    }
    unsigned int number = 0;
    if (ioctl(m, kTiocgptn, &number) != 0) {
        close(m);
        return false;
    }
    const std::string slave_path = std::string(kPtsPath) + "/" + std::to_string(number);
    int s = open(slave_path.c_str(), O_RDWR | O_NOCTTY | O_CLOEXEC);
    if (s < 0) {
        close(m);
        cleanup_pts_overlay();
        return false;
    }
    *master = m;
    *slave = s;
    return true;
}

bool allocate_pty(int* master, int* slave, bool* private_pts) {
    *private_pts = false;
    if (in_global_mount_ns()) return open_global_pty(master, slave);
    if (open_private_pts_pty(master, slave)) {
        *private_pts = true;
        return true;
    }
    // Preserve the Rust implementation's explicit fallback to stock devpts.
    cleanup_pts_overlay();
    return open_global_pty(master, slave);
}

bool set_raw(int fd, termios* saved) {
    termios raw {};
    if (tcgetattr(fd, &raw) != 0) return false;
    *saved = raw;
    cfmakeraw(&raw);
    return tcsetattr(fd, TCSAFLUSH, &raw) == 0;
}

void restore_termios(int fd, const termios& saved) {
    (void)tcsetattr(fd, TCSAFLUSH, &saved);
}

void copy_winsize(int source, int master) {
    winsize size {};
    if (ioctl(source, TIOCGWINSZ, &size) == 0) (void)ioctl(master, TIOCSWINSZ, &size);
}

void write_all(int fd, const char* data, size_t length) {
    size_t written = 0;
    while (written < length) {
        ssize_t result = write(fd, data + written, length - written);
        if (result > 0) {
            written += static_cast<size_t>(result);
        } else if (result < 0 && errno == EINTR) {
            continue;
        } else {
            return;
        }
    }
}

void pump(int from, int to) {
    char buffer[8192];
    for (;;) {
        ssize_t count = read(from, buffer, sizeof(buffer));
        if (count == 0) return;
        if (count < 0) {
            if (errno == EINTR) continue;
            return;
        }
        write_all(to, buffer, static_cast<size_t>(count));
    }
}

void watch_sigwinch(int master, int source) {
    sigset_t set;
    sigemptyset(&set);
    sigaddset(&set, SIGWINCH);
    // Block in this thread before spawning the waiter. The process is single
    // threaded at this call site; the waiter unblocks SIGWINCH and sigwaits.
    (void)pthread_sigmask(SIG_BLOCK, &set, nullptr);
    std::thread([master, source, set]() mutable {
        (void)pthread_sigmask(SIG_UNBLOCK, &set, nullptr);
        int signal_number = 0;
        for (;;) {
            copy_winsize(source, master);
            if (sigwait(&set, &signal_number) != 0) return;
        }
    }).detach();
}

int shell_status(pid_t child) {
    int status = 0;
    for (;;) {
        pid_t result = waitpid(child, &status, 0);
        if (result == child) break;
        if (result < 0 && errno == EINTR) continue;
        return 1;
    }
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
    return 1;
}

[[noreturn]] void relay_and_exit(int master, const Tty& tty, pid_t child,
                                 int saved_fd, const termios* saved, bool private_pts) {
    int watch_fd = tty.output ? STDOUT_FILENO : STDERR_FILENO;
    copy_winsize(watch_fd, master);
    watch_sigwinch(master, watch_fd);

    if (tty.input) std::thread(pump, STDIN_FILENO, master).detach();
    int destination = tty.output ? STDOUT_FILENO : STDERR_FILENO;
    std::thread(pump, master, destination).detach();

    int status = shell_status(child);
    std::this_thread::sleep_for(std::chrono::milliseconds(200));
    if (saved != nullptr) restore_termios(saved_fd, *saved);
    if (private_pts) cleanup_pts_overlay();
    _exit(status);
}
}  // namespace

bool prepare_pty() {
    const Tty tty{isatty(STDIN_FILENO) == 1, isatty(STDOUT_FILENO) == 1,
                  isatty(STDERR_FILENO) == 1};
    if (!tty.output && !tty.error) return true;

    int master = -1;
    int slave = -1;
    bool private_pts = false;
    if (!allocate_pty(&master, &slave, &private_pts)) return false;

    termios saved_termios {};
    int saved_fd = -1;
    bool saved_valid = false;
    // Make the original terminal raw before forking, preferring input.
    int raw_fd = tty.input ? STDIN_FILENO : (tty.output ? STDOUT_FILENO : STDERR_FILENO);
    if (set_raw(raw_fd, &saved_termios)) {
        saved_fd = raw_fd;
        saved_valid = true;
    }

    pid_t child = fork();
    if (child < 0) {
        if (saved_valid) restore_termios(saved_fd, saved_termios);
        close(master);
        close(slave);
        if (private_pts) cleanup_pts_overlay();
        return false;
    }
    if (child == 0) {
        close(master);
        (void)setsid();
        (void)ioctl(slave, TIOCSCTTY, 0);
        if ((tty.input && dup2(slave, STDIN_FILENO) < 0) ||
            (tty.output && dup2(slave, STDOUT_FILENO) < 0) ||
            (tty.error && dup2(slave, STDERR_FILENO) < 0)) {
            _exit(1);
        }
        close(slave);
        return true;
    }

    close(slave);
    relay_and_exit(master, tty, child, saved_fd,
                   saved_valid ? &saved_termios : nullptr, private_pts);
}
