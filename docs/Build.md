## Build

### Manager

The manager is built with Bazel (Bzlmod). The Bazel workspace root is the
repository root, and the manager targets live under `//manager/app`.

```sh
bazel build //manager/app:nekosu
```

The production target enables R8 and resource shrinking; CI builds it in the
optimized configuration:

```sh
bazel build -c opt //manager/app:nekosu_release
```

The release target only includes the Mochi theme. Canary and beta builds keep
all themes with `--define=nksu_themes=full`.
On non-release channels (`VERSION_CHANNEL` other than `release`, i.e. canary)
R8 keeps shrinking but disables obfuscation and optimization (`-dontobfuscate`
and `-dontoptimize` are generated into the R8 rules from the workspace status).

The APKs are written to `bazel-bin/manager/app/` (`nekosu.apk`,
`nekosu_release.apk`, and the corresponding `_unsigned.apk` outputs). Bazel
debug-signs the `.apk` files with `tools/signing/debug.keystore`; CI signs the
unsigned release APK with the release keystore when it is available.

Version metadata comes from `.bazelrc`'s workspace status command
(`tools/workspace_status.sh`), matching the previous Gradle contract:

| Environment variable | Meaning |
| --- | --- |
| `VERSION_CHANNEL` | `canary` (default), `beta`, or `release` |
| `VERSION_NAME` | Optional explicit `versionName` (used for release tags) |
| `MANAGER_ID` | Optional application ID override (default `me.aqnya.nekosu`) |

The manifest template is stamped by `//manager/app:generated_manifest` with
the resulting `versionCode`, `versionName` and application ID. The Kotlin
namespace (`me.aqnya.nekosu` for `R` and source imports) stays fixed so the
manager can still be authenticated by signing certificate and shared UID.

The userspace binaries are built in the same Bazel build graph: the C++
runtime `libncore.so` through
`//manager/app/src/main/cpp/ncore:libncore.so`, and the Rust boot patcher
`libboot.a` through `//manager:libboot` for `aarch64-linux-android` /
`arm64-v8a`. The manager targets depend on them directly, so a manager build
produces all native payloads without a separate artifact handoff. Bazel builds
the JNI bridge (`libneko.so`), the init wrapper (`libinit.so`), the standalone
`su` executable (`libsu.so`) and the standalone `resetprop` executable
(`libresetprop.so`) with the Android NDK toolchain via `rules_android_ndk`,
then packages all native libraries from the `//manager` targets.
`libneko.so` statically links `libboot.a`; no separate `libboot.so` is packaged.

The kernel's boot-time ncore bootstrap walks `/data/app` for the signed
`libncore.so` and `libsu.so` extracted from the manager APK, verifies both
signatures and installs them as `/data/adb/ncore` and `/data/adb/su`, then runs
`ncore install` to finish the runtime setup. The manager's bootstrap installer
runs the same ncore `install` command for app updates; the kernel redirects
`/system/bin/su` directly there. `ncore install` also installs the C++
`libresetprop.so` payload from the manager package as
`/data/adb/nksu/bin/resetprop`.

The binaries are built as part of the manager build; they can also be built
standalone with `ANDROID_NDK_HOME=/path/to/ndk bazel build
//manager/app/src/main/cpp/ncore:libncore.so //manager:libboot`. `libncore.so`
must be signed by the same key as the kernel's ncore signature; the
`//manager/app/src/main/cpp/ncore:libncore.so` and
`//manager/app/src/main/cpp:libsu.so` Bazel targets append the RSA-4096
signature themselves.  Signing key selection follows `NKSU_DEBUG_FLAG`
(default `y`): debug builds sign and verify only with the committed
`tools/signing/debug_signing_key.pem`, while release builds (`n`) sign and
verify only with `tools/signing/signing_key.pem` + `SIGNING_PASSWORD`
(unsigned if the release key is absent). The manager build requires:

- Bazel 9.4.0 (pinned in `.bazelversion`),
- Android SDK with platform 37 installed (`ANDROID_HOME`),
- Android NDK r29 (`ANDROID_NDK_HOME`),
- a Rust toolchain (stable) with the `aarch64-linux-android` target and
  `libclang` for bindgen (for `libboot` / bootparse).

CI also stages the kernel modules into `manager/app/src/main/assets/ko/`; when
present they are packaged into `assets/ko/` for the init_boot installer.

### Kernel module

The LKM is built through the same Bazel workspace. `//kernel:nksu` is a thin
wrapper around Linux Kbuild because each KMI needs its matching kernel headers,
modpost and vermagic; Bazel still provides the unified build entry point.

```sh
KDIR=/path/to/prepared/kernel/tree bazel build //kernel:nksu
```

The module is written to `bazel-bin/kernel/nksu.ko`. Set `NKSU_DEBUG_FLAG=n`
to build without debug mode. `KDIR` and the compiler environment (`CC`,
`HOSTCC`, `HOSTCXX`) are forwarded to Kbuild through `.bazelrc`.

CI builds the full KMI matrix with prebuilt DDK images published from
[`nksu-crew/ddk`](https://github.com/nksu-crew/ddk) and the same Bazel
target; see [.github/workflows/ko.yml](../.github/workflows/ko.yml).
