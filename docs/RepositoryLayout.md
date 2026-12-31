# Repository layout

The repository keeps the manager in a Gradle project rooted at `manager/` and
uses Bazel as the workspace entry for the kernel module, the C++ userspace
binaries and thin Gradle wrapper targets. Top-level directories group source
code by component.

```text
.
├── kernel/      GKI kernel module (Kbuild + C sources)
├── uapi/        Headers shared by the kernel and the manager userspace runtime
├── manager/     Gradle manager project and C++ userspace binaries
│   └── app/     Compose UI, Bazel native targets and resources under app/src/main/cpp/
├── tools/       Shared build tooling and signing material
│   └── signing/ Keystores, signing keys and the native payload signing script
├── docs/        Build and architecture documentation
└── .github/     CI workflows
```

## Directory responsibilities

- `kernel/` contains the out-of-tree `nksu` module. `//kernel:nksu` wraps
  Kbuild so every KMI builds through the same Bazel target. Its
  `.clang-format` lives next to the C sources it formats.
- `uapi/` is the single source of truth for the kernel/userspace ABI
  (`ioctl.h`, `selinux.h`, `version.h`). `kernel/` and `manager/` consume it
  through `//:uapi_kernel_headers` or workspace-relative paths.
- `manager/` is the Gradle root (`gradlew`, `settings.gradle.kts`,
  `gradle/libs.versions.toml`). `manager/app/src/main/cpp/ncore/` is the C++
  userspace runtime, with headers under `include/`, sources under `src/`, and
  embedded assets under `assets/` and `bin/`. The kernel control-channel
  wrapper lives in `manager/app/src/main/cpp/kzcall/` and is statically linked
  into ncore. Native targets are built directly by Bazel with the Android NDK
  (`tools/android_ndk.bzl`) and staged into `jniLibs/arm64-v8a` for Gradle.
- `manager/app/src/main/cpp/third_party/` contains vendored native
  dependencies used by the manager binaries.
- `manager/` also contains the Android manager application. Its previews and
  modules are described in `docs/ManagerArchitecture.md`;
  `manager/.editorconfig` scopes the Kotlin formatting rules to the manager
  sources.
- `manager/app/BUILD.bazel` and `manager/gradle_build.bzl` expose Bazel
  wrapper targets (`//manager/app:nekosu`, `nekosu_release`) that build the
  native `jniLibs` tree, invoke the Gradle project and copy its APK outputs.
- `manager/app/src/main/cpp/BUILD.bazel` and `ncore/BUILD.bazel` expose the
  native targets (`libinit.so`, `libsu.so`, `libresetprop.so`, `libncore.so`
  and `jni_libs`).
- `tools/` holds repository-wide build support:
  - `workspace_status.sh` feeds kernel and ncore commit metadata to Bazel.
  - `android_ndk.bzl` builds arm64-v8a native payloads with the Android NDK
    and stages the `jniLibs` tree.
  - `signing/` holds `debug.keystore`, the signing keys and
    `sign_binary.sh` which appends the RSA-4096 signature to signed payloads.

See [docs/Build.md](Build.md) for build instructions.
