// SPDX-License-Identifier: GPL-3.0-or-later
//
// rustc 默认不给 cdylib 写 SONAME，链接方（libneko.so）就会把构建机上的绝对
// 路径记进 DT_NEEDED，装到设备上直接找不到库。
//
// 只给 Android 的 cdylib 加这个参数：
// - rustc-cdylib-link-arg 不会影响同一次构建里 store 作为 rlib 被 ncore 链接；
// - 宿主机构建（docs 里的 C ABI 示例、macOS 开发机）没有 -soname，不能带。
fn main() {
    let target_os = std::env::var("CARGO_CFG_TARGET_OS").unwrap_or_default();
    if target_os == "android" {
        println!("cargo:rustc-cdylib-link-arg=-Wl,-soname,libstore.so");
    }
}
