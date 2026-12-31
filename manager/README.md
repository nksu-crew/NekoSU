# manager

NekoSU's Android manager and userspace runtime.

- `app/src/main/cpp/ncore/` — C++ userspace runtime, including the init_boot patcher.
  It talks to the kernel through the NekoSU UAPI ioctl interface (`uapi/ioctl.h`):
  - `include/` — public headers shared across the runtime subsystems
  - `src/` — CLI, boot events, module lifecycle, preinit, SELinux policy patching, installer payload discovery, assets and system helpers
  - `assets/` — installer script, banner and `.incbin` asset definitions
- `app/src/main/cpp/BUILD.bazel` and `ncore/BUILD.bazel` — Bazel native targets built with the Android NDK:
  - `libncore.so` — C++ runtime and init_boot patcher
  - `libinit.so` — static init wrapper
  - `libsu.so` — standalone su executable
  - `libresetprop.so` — standalone resetprop executable
  - `jni_libs` — tree artifact staging all four libraries in `jniLibs/arm64-v8a`
- `app/src/main/cpp/kzcall/` — kernel control-channel wrapper (`libkzcall`), statically linked into ncore so it is not shipped as a separate artifact
- `app/src/main/cpp/third_party/` — vendored dependencies: CLI11 2.7.2 (BSD-3-Clause), miniz 3.1.2 (MIT), zlib infback9 (zlib license) for Deflate64, and the LZMA SDK (public domain) for LZMA/XZ
- `app/src/main/cpp/ncore/src/init_boot.cpp` — the C++ `init_boot` patcher,
  invoked as `ncore init-boot patch <image> <module> <init> <output>`. It
  supports v3/v4 images and raw, gzip, XZ, LZ4, and LZMA ramdisks; rewritten
  non-gzip ramdisks are stored as raw cpio. BZip2 input fails explicitly.

The manager APK is built by Gradle rooted at `manager/`. Gradle does not
compile C++: the native payloads are built directly by Bazel with the Android
NDK, signed, and staged into `jniLibs/arm64-v8a` for Gradle to package. Kernel
control-channel ioctls and syscalls are implemented in Kotlin through
`ioctl-kmp`; root file reads run in Kotlin on a dedicated thread that calls
`setresuid` through it. Profile/feature persistence lives in the kernel.

Bazel exposes the native targets and the Gradle wrapper targets:
`//manager/app/src/main/cpp:jni_libs`,
`//manager/app/src/main/cpp/ncore:libncore.so`,
`//manager/app/src/main/cpp:libsu.so`. `//manager/app:nekosu_release` builds
and stages the native libraries before invoking Gradle. The manager build
produces `libncore.so` (signed) together with the APK. The kernel's boot-time
ncore bootstrap installs the verified `libncore.so` as `/data/adb/ncore` and
`libsu.so` as `/data/adb/su`, then runs `ncore install` to finish the runtime
setup. The manager's bootstrap installer runs the same `install` command. The
kernel redirects `/system/bin/su` there directly. `libresetprop.so` is installed
as `/data/adb/nksu/bin/resetprop` by `ncore install`.

## MIUIX interface

The MIUIX navigation, home, superuser, module and settings screens were adapted
from the [KernelSU manager by weishu and contributors](https://github.com/tiann/KernelSU/tree/747fc27a73651f152578496f953ee0efb6787919/manager/app/src/main/java/me/weishu/kernelsu/ui)
under the [GNU GPL v3](https://github.com/tiann/KernelSU/blob/747fc27a73651f152578496f953ee0efb6787919/LICENSE).
The NekoSU adaptation uses this manager's view models, installation flow,
project links and MIUIX search overlay.

## Manager identity

The kernel checks the APK signing certificate against `NKSU_MANAGER_CERTHASH`
on startup and after changes to `/data/system/packages.xml`. The manager UID
comes from the matching ABX package entry. The kernel revokes this identity
when the record disappears or the database cannot be verified.

For local builds, export `NKSU_MANAGER_CERTHASH` as the 64 hexadecimal digits
of the SHA-256 digest of the DER signing certificate before building both
the kernel module and the APK. An empty pin disables manager authorization.
The installer uses the same pin to locate native payloads. Deploy the updated
kernel and ncore together because the UID registration ioctl has been retired.

Run `python3 tools/tests/manager_abx.py` from the repository root for host
tests. Its optional `--device SHA256 PACKAGE UID` arguments check a binary
packages.xml supplied on standard input.

Local manager builds need Bazel 9.4.0, the Android NDK
(`ANDROID_NDK_HOME`), JDK 21+ and the Android SDK:

```sh
bazel build //manager/app/src/main/cpp:jni_libs
cd manager
./gradlew :app:assembleRelease
```

The Bazel wrapper builds and stages the native libraries automatically:

```sh
bazel build -c opt //manager/app:nekosu_release
```
