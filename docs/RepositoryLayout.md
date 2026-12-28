# Repository layout

The repository keeps the manager in a Gradle project rooted at `manager/` and
uses Bazel as the workspace entry for the kernel module and for thin Gradle
wrapper targets. Top-level directories group source code by component.

```text
.
├── kernel/      GKI kernel module (Kbuild + C sources)
├── uapi/        Headers shared by the kernel and the manager userspace runtime
├── manager/     Gradle manager project, C++ userspace binaries and Rust boot patcher
│   ├── app/     Compose UI, CMake native targets and resources under app/src/main/cpp/
│   └── boot/    Rust init_boot patcher crate (Cargo workspace member)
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
  into ncore and the JNI bridge. Native targets are built by CMake
  (`manager/app/src/main/cpp/CMakeLists.txt`).
- `manager/boot/` is the Rust `init_boot` patcher crate in the manager Cargo
  workspace; the Gradle `:app:buildLibboot` task builds it as a static
  `libboot.a` linked into `libneko.so`. `manager/BUILD.bazel` exposes the same
  artifact as `//manager:libboot`.
- `manager/app/src/main/cpp/third_party/` contains vendored native
  dependencies used by the manager binaries.
- `manager/` also contains the Android manager application. Its previews and
  modules are described in `docs/ManagerArchitecture.md`;
  `manager/.editorconfig` scopes the Kotlin formatting rules to the manager
  sources.
- `manager/app/BUILD.bazel` and `manager/gradle_build.bzl` expose Bazel
  wrapper targets (`//manager/app:nekosu`, `nekosu_release` and native
  payload aliases) that invoke the Gradle project and copy its outputs.
- `tools/` holds repository-wide build support:
  - `workspace_status.sh` feeds kernel commit metadata to Bazel.
  - `build_libboot.sh` builds the Rust boot patcher for `:app:buildLibboot`.
  - `signing/` holds `debug.keystore`, the signing keys and
    `sign_binary.sh` which appends the RSA-4096 signature to signed payloads.

See [docs/Build.md](Build.md) for build instructions.
