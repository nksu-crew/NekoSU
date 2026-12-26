# Repository layout

The repository is a single Bazel workspace. Top-level directories group source
code by component and keep shared build support out of the component trees.

```text
.
├── kernel/      GKI kernel module (Kbuild + C sources)
├── uapi/        Headers shared by the kernel and the manager userspace runtime
├── manager/     Android manager, C++ ncore runtime, Rust boot patcher and assets
│   ├── app/     Compose UI and C++ user-mode binaries under app/src/main/cpp/
│   └── boot/    Rust init_boot patcher crate (Cargo workspace member)
├── tools/       Shared build tooling, signing material and external patches
│   ├── patches/ Bazel external repository patches
│   └── signing/ Keystores, signing key location and signing rules
├── docs/        Build and architecture documentation
└── .github/     CI workflows
```

## Directory responsibilities

- `kernel/` contains the out-of-tree `nksu` module. `//kernel:nksu` wraps
  Kbuild so every KMI builds through the same Bazel target. Its
  `.clang-format` lives next to the C sources it formats.
- `uapi/` is the single source of truth for the kernel/userspace ABI
  (`ioctl.h`, `selinux.h`, `version.h`). `kernel/` and `manager/` consume it
  through `//:uapi_headers` or workspace-relative paths.
- `manager/app/src/main/cpp/ncore/` is the C++ userspace runtime
  (`//manager/app/src/main/cpp/ncore:libncore.so`), with headers under
  `include/`, sources under `src/`, and embedded assets under `assets/` and
  `bin/`.  The kernel control-channel wrapper lives in
  `manager/app/src/main/cpp/kzcall/` and is statically linked into ncore and
  the JNI bridge.
- `manager/boot/` is the Rust `init_boot` patcher crate in the manager Cargo
  workspace; Bazel builds it as `libboot.a` via `//manager:libboot`, linked into `libneko.so`.
- `manager/app/src/main/cpp/third_party/` contains vendored native
  dependencies used by the manager binaries.
- `manager/` also contains the Android manager application. Its previews and
  modules are described in `docs/ManagerArchitecture.md`;
  `manager/.editorconfig` scopes the Kotlin formatting rules to the manager
  sources.
- `tools/` holds repository-wide build support:
  - `workspace_status.sh` feeds version metadata to Bazel.
  - `version_manifest.bzl` stamps the generated Android manifests.
  - `signing/` holds `debug.keystore`, `sign.bzl` and the ignored locations
    for `signing_key.pem` / `release.keystore`.
  - `patches/` holds patches applied to Bazel module dependencies.

See [docs/Build.md](Build.md) for build instructions.
