// SPDX-License-Identifier: GPL-3.0-or-later
//! `libboot` — the init_boot patcher, exposed as a small C ABI.
//!
//! The patch logic (and its `bootparse` dependency) used to live inside
//! `libjni.so`. It is split out so the boot-image patcher can evolve and be
//! tested independently. `libjni.so` links this as a real shared object
//! (`DT_NEEDED`) and calls the exported symbols below; the Rust `jni` crate
//! does not link a Rust rlib of this crate.
//!
//! ABI contract:
//! - paths are NUL-terminated UTF-8 (`*const c_char`);
//! - `nksu_boot_patch_init_boot` returns 0 on success, -1 on failure;
//! - on failure, `*err_out` receives a heap-allocated NUL-terminated message
//!   that the caller **must** free with [`nksu_boot_free_string`];
//! - on success, `*err_out` is set to NULL.
//!
//! A NULL required pointer, or a path that is not valid UTF-8, is reported as
//! a failure with a message rather than causing undefined behaviour.

use std::ffi::{CStr, CString, c_char, c_int};
use std::ptr;

mod init_boot;

const NKSU_BOOT_OK: c_int = 0;
const NKSU_BOOT_ERR: c_int = -1;

/// Write a message into `*err_out` as a CString the caller frees later.
fn set_error(err_out: *mut *mut c_char, message: &str) {
    if err_out.is_null() {
        return;
    }
    let value = CString::new(message)
        .unwrap_or_else(|_| CString::new("invalid error message").expect("literal has no NUL"));
    unsafe { *err_out = value.into_raw() };
}

/// Copy a `*const c_char` path into an owned Rust String, or fail with a
/// message describing which argument was bad.
fn read_path(value: *const c_char, name: &str, err_out: *mut *mut c_char) -> Option<String> {
    if value.is_null() {
        set_error(err_out, &format!("{name}: null path"));
        return None;
    }
    let text = unsafe { CStr::from_ptr(value) }
        .to_str()
        .map_err(|e| e.to_string())
        .and_then(|s| {
            if s.is_empty() {
                Err(format!("{name}: empty path"))
            } else {
                Ok(s.to_owned())
            }
        });
    match text {
        Ok(path) => Some(path),
        Err(message) => {
            set_error(err_out, &message);
            None
        }
    }
}

/// Patch an `init_boot` image with the NekoSU init wrapper and LKM.
///
/// Mirrors the previous `Java_..._Ncore_patchBoot` behaviour: on success the
/// patched image is written to `output_path`; on failure `err_out` holds a
/// human-readable reason. The caller owns the error string.
#[unsafe(no_mangle)]
pub extern "C" fn nksu_boot_patch_init_boot(
    image_path: *const c_char,
    module_path: *const c_char,
    init_path: *const c_char,
    output_path: *const c_char,
    err_out: *mut *mut c_char,
) -> c_int {
    if !err_out.is_null() {
        unsafe { *err_out = ptr::null_mut() };
    }
    let (Some(image), Some(module), Some(init), Some(output)) = (
        read_path(image_path, "image", err_out),
        read_path(module_path, "module", err_out),
        read_path(init_path, "init", err_out),
        read_path(output_path, "output", err_out),
    ) else {
        return NKSU_BOOT_ERR;
    };

    match init_boot::patch_init_boot(&image, &module, &init, &output) {
        Ok(()) => NKSU_BOOT_OK,
        Err(e) => {
            log::error!("nksu_boot_patch_init_boot failed: {e:#}");
            set_error(err_out, &format!("{e:#}"));
            NKSU_BOOT_ERR
        }
    }
}

/// Free a string previously returned through `err_out`.
///
/// Passing NULL is a no-op, matching `free(3)`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn nksu_boot_free_string(value: *mut c_char) {
    if value.is_null() {
        return;
    }
    drop(unsafe { CString::from_raw(value) });
}
