# SPDX-License-Identifier: GPL-3.0-or-later

"""Bazel wrapper that builds the manager Rust boot patcher."""

def _neko_rust_bundle_impl(ctx):
    bundle = ctx.actions.declare_directory("rust_bundle")

    args = ctx.actions.args()
    args.add(ctx.info_file.path)
    args.add(bundle.path)

    ctx.actions.run_shell(
        inputs = ctx.files.srcs + [ctx.info_file],
        outputs = [bundle],
        arguments = [args],
        command = r"""
set -euo pipefail
info="$1"
out="$2"

: "${ANDROID_NDK_HOME:?ANDROID_NDK_HOME must point to the Android NDK}"

api_level="${ANDROID_NDK_API_LEVEL:-28}"
target="aarch64-linux-android"
prebuilt="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
bin="$prebuilt/bin"
sysroot="$prebuilt/sysroot"

test -x "$bin/${target}${api_level}-clang"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$bin/${target}${api_level}-clang"
export CC_aarch64_linux_android="$bin/${target}${api_level}-clang"
export CXX_aarch64_linux_android="$bin/${target}${api_level}-clang++"
export AR_aarch64_linux_android="$bin/llvm-ar"
export RANLIB_aarch64_linux_android="$bin/llvm-ranlib"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_AR="$bin/llvm-ar"
export BINDGEN_EXTRA_CLANG_ARGS_aarch64_linux_android="--target=${target}${api_level} --sysroot=$sysroot -I$sysroot/usr/include/$target"

export NKSU_GIT_COMMIT_COUNT="$(awk '$1 == "STABLE_NKSU_GIT_COMMIT_COUNT" { print $2 }' "$info")"
export NKSU_GIT_DESCRIBE="$(awk '$1 == "STABLE_NKSU_GIT_DESCRIBE" { print $2 }' "$info")"

work="$(mktemp -d "${TMPDIR:-/tmp}/manager-cargo.XXXXXX")"
trap 'rm -rf "$work"' EXIT

target_dir="${CARGO_TARGET_DIR:-$work/target}"
mkdir -p "$target_dir"

cargo build --release --locked --target "$target" \
    --target-dir "$target_dir" --manifest-path manager/Cargo.toml

mkdir -p "$out"
cp "$target_dir/$target/release/libboot.a" "$out/libboot.a"
""",
        mnemonic = "RustNeko",
        progress_message = "Building manager Rust boot patcher",
        use_default_shell_env = True,
        execution_requirements = {
            "no-sandbox": "1",
        },
    )

    return [DefaultInfo(files = depset([bundle]))]

neko_rust_bundle = rule(
    implementation = _neko_rust_bundle_impl,
    doc = "Builds libboot.a from the manager Cargo workspace.",
    attrs = {
        "srcs": attr.label_list(
            allow_files = True,
            mandatory = True,
            doc = "Rust workspace sources, manifests, Cargo.lock and shared UAPI headers.",
        ),
    },
)
