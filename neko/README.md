# neko

NekoSU's userspace runtime.

- `ncore/` — ported from [KernelSU](https://github.com/tiann/KernelSU) (GPL-3.0-or-later).
  The KernelSU kernel interface is replaced by the NekoSU adapter in `kzcall/`.
  Its source is grouped by responsibility:
  - `boot/` — anti-brick bookkeeping and `post-fs-data` / `service` / boot-complete events
  - `manager/` — manager package discovery and ABX/packages.xml scanning
  - `module/` — module lifecycle, scripts, configs, hot install and metamodules
  - `selinux/` — sepolicy parsing/patching and file-context restoration
  - `system/` — `resetprop` and filesystem/process/property helpers; `su` is built separately under `su/` as a C++ executable
  - `assets.rs`, `cli.rs`, `defs.rs` — embedded runtime assets, CLI dispatch and constants
- `jni/` — the Rust JNI bridge (`libjni.so`). The manager loads it only from
  the init_boot installer; the runtime control channel still uses
  `manager/app/src/main/cpp/jni/neko_jni.cpp` (libneko.so). `libjni.so` links
  `libboot.so` at link time (`DT_NEEDED`) and calls its exported C ABI to patch
  an image. The `vendor_boot` patcher still lives in `jni/src/patch/` but is not
  reachable from the app.
- `boot/` — the `init_boot` patcher, split out of `jni/` into its own cdylib
  (`libboot.so`). It owns the `bootparse` dependency and exports a small C ABI
  (`nksu_boot_patch_init_boot` / `nksu_boot_free_string`) declared by the JNI
  bridge as `extern "C"`. Building it as a shared object lets the patcher
  evolve independently of the JNI layer.
- `store/` — the unified profile/feature store backed by
  `/data/adb/nksu/profile`. It is an rlib for `ncore` and is also built as
  `libstore.so`, a standalone C ABI library declared in
  `store/include/nksu_store.h`. The C ABI exchanges the `nksu_profile_entry`
  and `nksu_feature_entry` structs; the protobuf encoding remains internal to
  the Rust path. `neko.yml` builds the cdylib; the manager's CMake step links
  the staged `libstore.so` into `libneko.so`; `store/build.rs` supplies the
  SONAME so the device linker finds it at runtime.
- `bootparse` (Git dependency) — the boot/vendor_boot image library the patcher
  is built on: AOSP headers via bindgen, block extraction with compression
  detection, a newc `cpio` reader/writer and the vendor_boot repacker.

`ncore`, `boot`, `jni` and `store` are cross-compiled by the standalone
[neko.yml](../.github/workflows/neko.yml) workflow (`cargo build --target
aarch64-linux-android`). The same workflow uses the Android NDK to build the
standalone C++ executable under `su/`. Its `neko-arm64` artifact contains
`libncore.so` (signed), `libboot.so`, `libjni.so`, `libstore.so` and
`libnksu_su.so`; `build.yml` stages all of them into
`manager/app/src/main/jniLibs/arm64-v8a`. The kernel's boot-time ncore
bootstrap copies `libnksu_su.so` next to the signed `libncore.so` to
`/data/adb/nksu-su` with mode 0755; the manager's bootstrap installer also
stages it at `/data/adb/nksu/bin/nksu-su`, then ncore installs it to
`/data/adb/nksu-su`; the kernel redirects `/system/bin/su`
there directly. `libjni.so` carries a `DT_NEEDED`
entry for `libboot.so`, so the two must be staged together. The manager's
`libneko.so` and the init wrapper (`libinit.so`) are built by the app's CMake
step and link the staged `libstore.so`. The Android linker, `CC`/`AR` and
bindgen sysroot must be configured in the neko workflow environment; it exports
them from the NDK.

Local manager builds need all five `.so` files, including `libnksu_su.so`, in
`manager/app/src/main/jniLibs/arm64-v8a`; download the artifact from a neko.yml
run first. Gradle no longer builds an AAR or invokes cargo.

### Store C ABI

`libstore.so` exposes the profile/feature store through
`store/include/nksu_store.h`. The header is self-contained and uses plain
structs (`nksu_profile_entry`, `nksu_feature_entry`); `*_list` returns one
malloc-owned block that the caller releases with `nksu_store_free`. Build and
link it with:

```sh
cd neko
cargo build -p store --release
cc client.c -I store/include -L target/release -lstore
```

A minimal client:

```c
nksu_profile_entry entry = {
    .uid = 1000,
    .root_uid = 0,
    .caps = 0,
    .ns = 0,
    .domain = "u:r:su:s0",
};
nksu_store_profile_save(&entry);

nksu_profile_entry *profiles = NULL;
size_t count = 0;
if (nksu_store_profile_list(&profiles, &count) == NKSU_STORE_OK) {
    for (size_t i = 0; i < count; i++) {
        /* profiles[i].uid, profiles[i].domain, ... */
    }
    nksu_store_free(profiles);
}
```

Writes require root and update `/data/adb/nksu/profile`; `*_list` results are
released with `nksu_store_free`.

Most Rust dependencies come from crates.io or are vendored under `third_party/`
(`prop-rs`/`prop-rs-android`). The patcher's `bootparse` dependency is pinned to
a Git revision in `Cargo.lock`.
