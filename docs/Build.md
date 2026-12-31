## Build

### Manager

The manager APK is a normal Gradle project rooted at `manager/` (wrapper pinned
to Gradle 9.9.4). Gradle does not compile C++: the native targets under
`manager/app/src/main/cpp/` are built directly by Bazel with the Android NDK
(`tools/android_ndk.bzl`) and staged as a `jniLibs/arm64-v8a` tree that Gradle
packages.

```sh
# Build native payloads, then package them with Gradle:
bazel build //manager/app/src/main/cpp:jni_libs
cd manager
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

Bazel remains the repository's unified entry point for the kernel and native
payloads, and its manager targets build and stage the native libraries before
delegating APK packaging to Gradle:

```sh
bazel build //manager/app:nekosu
bazel build -c opt //manager/app:nekosu_release
# Native payloads and jniLibs tree exposed individually:
bazel build //manager/app/src/main/cpp:jni_libs
bazel build //manager/app/src/main/cpp/ncore:libncore.so
```

The native `jniLibs` tree is written to
`bazel-bin/manager/app/src/main/cpp/jniLibs/arm64-v8a/`; direct Gradle builds
read it from there by default (override with `-PnksuJniLibsDir=<dir>`).

The release target enables R8 and resource shrinking. The release channel
(`VERSION_CHANNEL=release` or `-PversionChannel=release`) sets
`BuildConfig.FULL_THEMES=false`, so the Kotlin code only wires up the Mochi
theme and R8 removes the unused theme pages; canary and beta builds keep all
themes. On non-release channels R8 keeps shrinking but disables obfuscation and
optimization (`proguard-non-release.pro`).

The APKs are written to `manager/app/build/outputs/apk/` and, through the Bazel
bridge, to `bazel-bin/manager/app/nekosu.apk` / `nekosu_release.apk`. Debug
builds use `tools/signing/debug.keystore`; release builds are signed when
`tools/signing/release.keystore` plus `KEYSTORE_PASSWORD`, `KEY_ALIAS` and
`KEY_PASSWORD` are available, otherwise they remain unsigned.

Version metadata:

| Variable / property | Meaning |
| --- | --- |
| `VERSION_CHANNEL` / `-PversionChannel` | `canary` (default), `beta`, or `release` |
| `VERSION_NAME` / `-PversionNameOverride` | Optional explicit `versionName` (used for release tags) |
| `MANAGER_ID` / `-PmanagerId` | Optional application ID override (default `me.aqnya.nekosu`) |
| `REQUIRE_RELEASE_SIGNING` / `-PrequireReleaseSigning` | Fail if release signing material is missing |

The Kotlin namespace (`me.aqnya.nekosu` for `R` and source imports) stays fixed
so the manager can still be authenticated by signing certificate and shared
UID.

The userspace binaries are built directly by Bazel using the NDK clang driver:
the C++ runtime `libncore.so` (including the init_boot patcher), the init
wrapper `libinit.so`, the standalone `su` executable `libsu.so` and the
standalone `resetprop` executable `libresetprop.so`.
`libncore.so`, `libsu.so` and `libresetprop.so` are stripped at link time and
signed after linking by `tools/signing/sign_binary.sh`, which appends the
RSA-4096/SHA-256 signature verified by the kernel. AGP is configured to keep
those `.so` files from being stripped again while packaging.

Signing key selection follows `NKSU_DEBUG_FLAG` (default `y`): debug builds use
the committed `tools/signing/debug_signing_key.pem`, while release builds (`n`)
use `tools/signing/signing_key.pem` + `SIGNING_PASSWORD` (unsigned if the
release key is absent).

The manager build requires:

- JDK 21 or newer (Gradle wrapper downloads Gradle 9.9.4),
- Android SDK with platform 37.2 and build-tools 37.0.0 (`ANDROID_HOME`),
- Android NDK r29 (`ANDROID_NDK_HOME`, Linux x86_64 host toolchain;
  `ANDROID_NDK_API_LEVEL` defaults to 31),
- Bazel 9.4.0 for the native payloads and kernel module.

CI also stages the kernel modules into `manager/app/src/main/assets/ko/`; when
present they are packaged into `assets/ko/` for the init_boot installer.

### Kernel module

The LKM is built through the Bazel workspace. `//kernel:nksu` is a thin wrapper
around Linux Kbuild because each KMI needs its matching kernel headers, modpost
and vermagic; Bazel still provides the build entry point.

```sh
KDIR=/path/to/prepared/kernel/tree bazel build //kernel:nksu
```

The module is written to `bazel-bin/kernel/nksu.ko`. Set `NKSU_DEBUG_FLAG=n`
to build without debug mode. `KDIR` and the compiler environment (`CC`,
`HOSTCC`, `HOSTCXX`) are forwarded to Kbuild through `.bazelrc`.

CI builds the full KMI matrix with prebuilt DDK images published from
[`nksu-crew/ddk`](https://github.com/nksu-crew/ddk) and the same Bazel target;
see [.github/workflows/ko.yml](../.github/workflows/ko.yml).
