#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
: "${ANDROID_NDK_HOME:?ANDROID_NDK_HOME must point to the Android NDK}"

api_level="${ANDROID_NDK_API_LEVEL:-28}"
target="aarch64-linux-android"
prebuilt="${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/linux-x86_64"
bin="${prebuilt}/bin"
sysroot="${prebuilt}/sysroot"

test -x "${bin}/${target}${api_level}-clang"

export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="${bin}/${target}${api_level}-clang"
export CC_aarch64_linux_android="${bin}/${target}${api_level}-clang"
export CXX_aarch64_linux_android="${bin}/${target}${api_level}-clang++"
export AR_aarch64_linux_android="${bin}/llvm-ar"
export RANLIB_aarch64_linux_android="${bin}/llvm-ranlib"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_AR="${bin}/llvm-ar"
export BINDGEN_EXTRA_CLANG_ARGS_aarch64_linux_android="--target=${target}${api_level} --sysroot=${sysroot} -I${sysroot}/usr/include/${target}"

target_dir="${CARGO_TARGET_DIR:-${repo_root}/manager/target}"
mkdir -p "${target_dir}"

cargo build --release --locked --target "${target}" \
    --target-dir "${target_dir}" --manifest-path "${repo_root}/manager/Cargo.toml"

out_dir="${repo_root}/manager/app/build/generated/nekosu-libboot"
mkdir -p "${out_dir}"
cp "${target_dir}/${target}/release/libboot.a" "${out_dir}/libboot.a"
