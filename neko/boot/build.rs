// SPDX-License-Identifier: GPL-3.0-or-later
//
// rustc does not write a SONAME into a cdylib by default. Without it, libjni
// would record the build machine's absolute path in DT_NEEDED and fail to
// load libboot.so on the device. Only Android cdylibs get the flag, matching
// the convention already used by the `store` crate.
fn main() {
    let target_os = std::env::var("CARGO_CFG_TARGET_OS").unwrap_or_default();
    if target_os == "android" {
        println!("cargo:rustc-cdylib-link-arg=-Wl,-soname,libboot.so");
    }
}
