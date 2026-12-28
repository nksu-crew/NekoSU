# manager

NekoSU's Android manager and userspace runtime.

- `app/src/main/cpp/ncore/` — C++ userspace runtime.
  It talks to the kernel through the NekoSU UAPI ioctl interface (`uapi/ioctl.h`):
  - `include/` — public headers shared across the runtime subsystems
  - `src/` — CLI, boot events, module lifecycle, preinit, SELinux policy patching, manager/ABX scanning, assets and system helpers
  - `assets/` — installer script, banner and `.incbin` asset definitions
  - `bin/aarch64/busybox.zst` — bundled BusyBox, compressed with zstd -22 --ultra
- `app/src/main/cpp/CMakeLists.txt` — CMake project building all native binaries:
  - `libncore.so` — C++ runtime
  - `libneko.so` — JNI bridge, statically linking `libboot.a` and `kzcall`
  - `libinit.so` — static init wrapper
  - `libsu.so` — standalone su executable
  - `libresetprop.so` — standalone resetprop executable
- `app/src/main/cpp/kzcall/` — kernel control-channel wrapper (`libkzcall`), statically linked into ncore and the JNI bridge (`libneko.so`) so it is not shipped as a separate artifact
- `app/src/main/cpp/third_party/` — vendored dependencies: CLI11 2.7.2 (BSD-3-Clause), miniz 3.1.2 (MIT), zlib infback9 (zlib license) for Deflate64, the LZMA SDK (public domain) for LZMA/XZ, and zstd (BSD-3-Clause) for busybox decompression
- `boot/` — the Rust `init_boot` patcher, built as a static library
  (`libboot.a`). It owns the `bootparse` dependency and exports a small C ABI
  (`nksu_boot_patch_init_boot` / `nksu_boot_free_string`) declared by
  `boot/include/boot.h` and called from the C++ JNI bridge.
- `bootparse` (Git dependency) — the boot/vendor_boot image library the patcher
  is built on: AOSP headers via bindgen, block extraction with compression
  detection, a newc `cpio` reader/writer and the vendor_boot repacker.

The manager is a Gradle project rooted at `manager/`. `./gradlew :app:assembleRelease`
builds `libboot.a`, runs the CMake native build through AGP's
`externalNativeBuild`, signs the kernel-verified native payloads and packages the
APK. The C++ JNI bridge lives in `manager/app/src/main/cpp/jni/` and is built as
`libneko.so`; it owns the control-channel ioctl calls, root file reads and the
call into `libboot` for init_boot patching. Profile/feature persistence lives in
the kernel.

The C++ `ncore` runtime and the Rust `boot` patcher are part of the Gradle build;
Bazel exposes wrapper targets that delegate to Gradle:
`//manager/app/src/main/cpp/ncore:libncore.so`, `//manager/app/src/main/cpp:libsu.so`
and `//manager:libboot`. The manager build produces `libncore.so` (signed)
together with the APK without a separate `libboot.so`. The kernel's boot-time
ncore bootstrap installs the verified `libncore.so` as `/data/adb/ncore` and
`libsu.so` as `/data/adb/su`, then runs `ncore install` to finish the runtime
setup. The manager's bootstrap installer runs the same `install` command. The
kernel redirects `/system/bin/su` there directly. `libresetprop.so` is installed
as `/data/adb/nksu/bin/resetprop` by `ncore install`.

Local manager builds need the Android NDK (`ANDROID_NDK_HOME`), JDK 21+,
CMake/Ninja, a Rust toolchain with the `aarch64-linux-android` target, and
`libclang` for bindgen (required by the `libboot` patcher):

```sh
cd manager
./gradlew :app:assembleRelease
```

Most Rust dependencies come from crates.io. The patcher's `bootparse`
dependency is pinned to a Git revision in `Cargo.lock`.
