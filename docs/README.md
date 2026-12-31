<!-- SPDX-License-Identifier: GPL-3.0-or-later -->

<div align="center">
  <img src="../asset/6018.png" alt="NekoSU icon" width="128">

  <h1>NekoSU</h1>

  <p><strong>Kernel-level root for Android.</strong><br>
  A Compose manager, a C++ userspace runtime and boot-image patcher, and a
  GKI kernel module.</p>

  <p>
    <a href="https://github.com/nksu-crew/NekoSU/actions/workflows/build.yml"><img src="https://github.com/nksu-crew/NekoSU/actions/workflows/build.yml/badge.svg" alt="Build"></a>
    <a href="https://github.com/nksu-crew/NekoSU/releases"><img src="https://img.shields.io/github/v/release/nksu-crew/NekoSU?style=flat-square&include_prereleases&label=release" alt="Release"></a>
    <img src="https://img.shields.io/badge/Android-12%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 12+">
    <img src="https://img.shields.io/badge/Kotlin-2.4-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin">
    <a href="../LICENSE"><img src="https://img.shields.io/github/license/nksu-crew/NekoSU?style=flat-square" alt="License"></a>
  </p>

  <p>
    <a href="README.md">English</a> ·
    <a href="README.zh-CN.md">简体中文</a>
  </p>
</div>

---

## Overview

NekoSU is a kernel-assisted root implementation for modern Android devices.
Privileged operations are kept inside a small GKI kernel module, while policy
decisions, module management, boot-image patching, and the manager-facing API
live in the C++ userspace runtime and Android manager.

The manager APK is built with Gradle from `manager/`; its C++ userspace
binaries are built directly by Bazel and staged into `jniLibs`. Bazel remains
the workspace entry for the kernel module and native payloads, and wraps the
Gradle APK build. The project follows a fast-fail design: failures are reported
explicitly rather than silently ignored. The kernel module resolves unexported
symbols dynamically so that `nksu` can be loaded with `insmod` without relying
on the userspace tool.

## Requirements

- Android 12 or newer (`minSdk 31`)
- `arm64-v8a` ABI
- A compatible GKI kernel for the `nksu` module

## Installation

1. Download the latest manager APK from
   [Releases](https://github.com/nksu-crew/NekoSU/releases).
2. Back up your current `init_boot` partition.
3. Open the manager and use the built-in installer to patch the `init_boot` image.
4. Flash the patched `init_boot` image.

> [!WARNING]
> NekoSU is under active development. **Do not use CI-built artifacts.**
> Builds produced by GitHub Actions may be unstable and can leave your device
> unbootable. Always use artifacts from the official releases.

## Building from Source

The manager's native payloads and kernel builds use Bazel, while the APK is
packaged with the Gradle wrapper under `manager/`. See
[docs/Build.md](Build.md) for the full toolchain requirements and build
instructions.

```sh
# Manager APK (Bazel wrapper builds jniLibs and delegates packaging to Gradle)
bazel build -c opt //manager/app:nekosu_release
# Or prebuild jniLibs with Bazel, then package with Gradle directly
bazel build //manager/app/src/main/cpp:jni_libs
(cd manager && ./gradlew :app:assembleRelease)

# Kernel module against a prepared kernel tree
KDIR=/path/to/kernel/tree bazel build //kernel:nksu
```

## Credits

Boot image parsing and patching are implemented in
`manager/app/src/main/cpp/ncore/`.
Third-party components under `manager/app/src/main/cpp/third_party/` retain
their original licenses.

## License

NekoSU is free software: you can redistribute it and/or modify it under the
terms of the GNU General Public License as published by the Free Software
Foundation, either version 3 of the License, or (at your option) any later
version.

See [LICENSE](../LICENSE) for the full license text.
