// SPDX-License-Identifier: GPL-3.0-or-later
//! Allocate a root-shell pty and relay it to the caller's terminal.
//!
//! `pm`/`am` hand the caller's terminal to system_server through the binder
//! ShellCallback.  system_server may write the generic `devpts` type but not
//! an app-owned devpts type, so running them on the app's own tty requires
//! either a policy loophole (granting system_server access to every app pty)
//! or relabeling the app's tty (a root-solution fingerprint).
//!
//! Instead `su` opens a fresh pty in the generic type, runs the shell on it,
//! and relays bytes to the caller's original terminal.  The app tty is never
//! touched, and system_server only ever writes the root-shell pty.
//!
//! The relay runs in the parent (the original `su` process); the shell runs
//! in the forked child, so `su` still returns the shell's exit status.

#![allow(clippy::pedantic)]

use std::ffi::c_int;
use std::io;
use std::mem::MaybeUninit;
use std::os::fd::RawFd;
use std::process::exit;
use std::ptr::null_mut;
use std::thread;
use std::time::Duration;

use anyhow::{anyhow, Result};

/// Allocate a root-shell pty when the caller's output is a terminal.
///
/// The forked child returns and continues as the shell with the new pty as
/// its stdio.  The parent becomes the relay and exits with the shell's status
/// once the pty closes.
///
/// # Errors
///
/// Returns an error if the pty cannot be allocated or forked.  The caller
/// logs it and keeps the original terminal, so `su` itself still works.
pub fn prepare_pty() -> Result<()> {
    let tty = Tty {
        input: is_tty(0),
        output: is_tty(1),
        error: is_tty(2),
    };
    if !tty.output && !tty.error {
        return Ok(());
    }

    let mut master: c_int = -1;
    let mut slave: c_int = -1;
    // SAFETY: openpty only writes the two out-parameters; null termios and
    // winsize ask for the system defaults.
    let rc = unsafe {
        libc::openpty(
            &mut master,
            &mut slave,
            null_mut(),
            std::ptr::null(),
            std::ptr::null(),
        )
    };
    if rc != 0 {
        return Err(anyhow!("openpty: {}", io::Error::last_os_error()));
    }

    // Make the caller's tty raw before forking.  Prefer the input tty so the
    // relay reads raw bytes; otherwise use the output tty to stop the
    // terminal driver from applying output post-processing twice.  The relay
    // restores it when the shell exits.
    let saved: Option<(c_int, libc::termios)> = if tty.input {
        set_raw(0).map(|termios| (0, termios))
    } else if tty.output {
        set_raw(1).map(|termios| (1, termios))
    } else {
        set_raw(2).map(|termios| (2, termios))
    };

    // SAFETY: fork() takes no arguments and has no memory safety
    // requirements.  `su` is single-threaded before this point.
    let child = unsafe { libc::fork() };
    if child < 0 {
        let error = io::Error::last_os_error();
        if let Some((fd, termios)) = &saved {
            restore_termios(*fd, termios);
        }
        // SAFETY: both fds are owned by this process.
        unsafe {
            libc::close(master);
            libc::close(slave);
        }
        return Err(anyhow!("fork pty relay: {error}"));
    }

    if child == 0 {
        // The child becomes the shell.  It has no use for the master end.
        // SAFETY: master/slave are valid fds; setsid/TIOCSCTTY are
        // best-effort (without them the pty still carries stdio).
        unsafe {
            libc::close(master);
            let _ = libc::setsid();
            let _ = libc::ioctl(slave, libc::TIOCSCTTY, 0);
            if (tty.input && libc::dup2(slave, 0) < 0)
                || (tty.output && libc::dup2(slave, 1) < 0)
                || (tty.error && libc::dup2(slave, 2) < 0)
            {
                libc::_exit(1);
            }
            libc::close(slave);
        }
        return Ok(());
    }

    // The parent relays the new pty to the caller's original terminal.
    // SAFETY: the child owns the slave end.
    unsafe {
        libc::close(slave);
    }
    relay(master, tty, child, saved)
}

struct Tty {
    input: bool,
    output: bool,
    error: bool,
}

fn relay(
    master: RawFd,
    tty: Tty,
    child: libc::pid_t,
    saved: Option<(c_int, libc::termios)>,
) -> ! {
    let watch_fd = if tty.output { 1 } else { 2 };
    copy_winsize(watch_fd, master);
    watch_sigwinch(master, watch_fd);

    if tty.input {
        thread::spawn(move || pump(0, master));
    }
    let destination = if tty.output { 1 } else { 2 };
    thread::spawn(move || pump(master, destination));

    // Wait for the shell, not for the pty to close: a background process may
    // keep the slave open long after `su` should have returned.  The short
    // grace period lets the output pump drain the last pty buffer.
    let status = wait_status(child);
    thread::sleep(Duration::from_millis(200));

    if let Some((fd, termios)) = &saved {
        restore_termios(*fd, termios);
    }
    exit(status);
}

fn is_tty(fd: c_int) -> bool {
    // SAFETY: isatty only inspects the fd.
    unsafe { libc::isatty(fd) == 1 }
}

fn set_raw(fd: c_int) -> Option<libc::termios> {
    // SAFETY: zeroed termios is a valid value; tcgetattr fills it.
    let mut termios: libc::termios = unsafe { std::mem::zeroed() };
    // SAFETY: termios is a valid out-parameter.
    if unsafe { libc::tcgetattr(fd, &mut termios) } != 0 {
        return None;
    }
    // SAFETY: termios is plain data and has no destructor.
    let saved = unsafe { std::ptr::read(&termios) };
    // SAFETY: termios was initialized by tcgetattr.
    unsafe {
        libc::cfmakeraw(&mut termios);
        if libc::tcsetattr(fd, libc::TCSAFLUSH, &termios) != 0 {
            return None;
        }
    }
    Some(saved)
}

fn copy_winsize(source: c_int, master: RawFd) {
    // SAFETY: ioctl writes a winsize into the uninitialized buffer only on
    // success; the buffer is then passed back to ioctl.
    unsafe {
        let mut size = MaybeUninit::<libc::winsize>::uninit();
        if libc::ioctl(source, libc::TIOCGWINSZ, size.as_mut_ptr()) == 0 {
            libc::ioctl(master, libc::TIOCSWINSZ, size.as_ptr());
        }
    }
}

fn restore_termios(fd: c_int, termios: &libc::termios) {
    // SAFETY: termios was returned by tcgetattr on this fd.
    unsafe {
        let _ = libc::tcsetattr(fd, libc::TCSAFLUSH, termios);
    }
}

fn watch_sigwinch(master: RawFd, source: c_int) {
    // SAFETY: sigemptyset/sigaddset initialize the set in place.
    let mut set = MaybeUninit::<libc::sigset_t>::uninit();
    unsafe {
        libc::sigemptyset(set.as_mut_ptr());
        libc::sigaddset(set.as_mut_ptr(), libc::SIGWINCH);
        libc::pthread_sigmask(libc::SIG_BLOCK, set.as_ptr(), null_mut());
    }

    thread::spawn(move || {
        // SAFETY: same initialization as above; this thread unblocks the
        // signal and waits for it.
        unsafe {
            let mut set = MaybeUninit::<libc::sigset_t>::uninit();
            libc::sigemptyset(set.as_mut_ptr());
            libc::sigaddset(set.as_mut_ptr(), libc::SIGWINCH);
            libc::pthread_sigmask(libc::SIG_UNBLOCK, set.as_ptr(), null_mut());

            let mut sig: c_int = 0;
            loop {
                copy_winsize(source, master);
                if libc::sigwait(set.as_ptr(), &mut sig) != 0 {
                    break;
                }
            }
        }
    });
}

fn pump(from: RawFd, to: RawFd) {
    let mut buffer = [0_u8; 8192];
    loop {
        // SAFETY: buffer is writable for its full length.
        let count = unsafe { libc::read(from, buffer.as_mut_ptr().cast(), buffer.len()) };
        if count == 0 {
            return;
        }
        if count < 0 {
            if io::Error::last_os_error().kind() == io::ErrorKind::Interrupted {
                continue;
            }
            return;
        }
        let mut written = 0;
        let count = count as usize;
        while written < count {
            // SAFETY: the source slice is within the initialized part of
            // buffer; `to` is a valid fd.
            let result = unsafe {
                libc::write(
                    to,
                    buffer[written..].as_ptr().cast(),
                    count - written,
                )
            };
            if result <= 0 {
                if io::Error::last_os_error().kind() == io::ErrorKind::Interrupted {
                    continue;
                }
                return;
            }
            written += result as usize;
        }
    }
}

fn wait_status(child: libc::pid_t) -> c_int {
    let mut status: c_int = 0;
    loop {
        // SAFETY: waitpid writes to `status` and takes the child pid.
        let result = unsafe { libc::waitpid(child, &mut status, 0) };
        if result == child {
            break;
        }
        if result < 0 && io::Error::last_os_error().raw_os_error() == Some(libc::EINTR) {
            continue;
        }
        break;
    }
    if libc::WIFEXITED(status) {
        libc::WEXITSTATUS(status)
    } else if libc::WIFSIGNALED(status) {
        128 + libc::WTERMSIG(status)
    } else {
        1
    }
}
