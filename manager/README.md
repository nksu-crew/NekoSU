# manager

NekoSU's Android manager and userspace runtime.

- `app/src/main/cpp/ncore/` — C++ userspace runtime.
  It talks to the kernel through the NekoSU UAPI ioctl interface (`uapi/ioctl.h`):
  - `include/` — public headers shared across the runtime subsystems
  - `src/` — CLI, boot events, module lifecycle, preinit, SELinux policy patching, manager/ABX scanning, assets and system helpers
  - `assets/` — installer script, banner and `.incbin` asset definitions
  - `bin/aarch64/busybox.zst` — bundled BusyBox, compressed with zstd -22 --ultra
- `app/src/main/cpp/kzcall/` — kernel control-channel wrapper (`libkzcall`), statically linked into ncore and the JNI bridge (`libneko.so`) so it is not shipped as a separate artifact
- `app/src/main/cpp/third_party/` — vendored dependencies: CLI11 2.7.2 (BSD-3-Clause), miniz 3.1.2 (MIT), zlib infback9 (zlib license) for Deflate64, the LZMA SDK (public domain) for LZMA/XZ, and zstd (BSD-3-Clause) for busybox decompression
- `boot/` — the Rust `init_boot` patcher, built as a static library
  (`libboot.a`). It owns the `bootparse` dependency and exports a small C ABI
  (`nksu_boot_patch_init_boot` / `nksu_boot_free_string`) declared by
  `boot/include/boot.h` and called from the C++ JNI bridge.
- `bootparse` (Git dependency) — the boot/vendor_boot image library the patcher
  is built on: AOSP headers via bindgen, block extraction with compression
  detection, a newc `cpio` reader/writer and the vendor_boot repacker.

The manager's C++ JNI bridge lives in `manager/app/src/main/cpp/jni/` and is
built as `libneko.so` by the Bazel target `//manager/app/src/main/cpp:libneko.so`.
It owns the control-channel ioctl calls, root file reads and the call into
`libboot` for init_boot patching; profile/feature persistence lives in the
kernel.

The C++ `ncore` runtime and the Rust `boot` patcher are built in the root Bazel
workspace through `//manager/app/src/main/cpp/ncore:libncore.so` and
`//manager:libboot`; the manager targets depend on them directly, and `libboot.a`
is linked into `libneko.so`, so the manager build produces `libncore.so`
(signed) together with the APK without a separate `libboot.so`. The standalone C++ su
executable (`libsu.so`) is built under `manager/app/src/main/cpp/su` and signed
by its Bazel target. The kernel's boot-time ncore bootstrap installs the
verified `libncore.so` as `/data/adb/ncore` and `libsu.so` as `/data/adb/su`,
then runs `ncore install` to finish the runtime setup. The manager's bootstrap
installer runs the same `install` command. The kernel redirects `/system/bin/su`
there directly. The manager's `libneko.so`, the init wrapper (`libinit.so`),
`libsu.so` and `libresetprop.so` are built by the app's Bazel C++ targets;
`libneko.so` statically links `libboot.a`. `libresetprop.so` is installed as
`/data/adb/nksu/bin/resetprop` by `ncore install`.

Local manager builds need the Android NDK (`ANDROID_NDK_HOME`), a Rust
toolchain with the `aarch64-linux-android` target, and `libclang` for bindgen
(required by the `libboot` patcher). The binaries can also be built
standalone with
`ANDROID_NDK_HOME=... bazel build //manager/app/src/main/cpp/ncore:libncore.so //manager:libboot`.

Most Rust dependencies come from crates.io. The patcher's `bootparse`
dependency is pinned to a Git revision in `Cargo.lock`.
