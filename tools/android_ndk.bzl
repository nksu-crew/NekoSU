# SPDX-License-Identifier: GPL-3.0-or-later

"""Bazel rules for building arm64-v8a Android binaries with the Android NDK."""

_NDK_SETUP = r"""
set -euo pipefail
ndk="${ANDROID_NDK_HOME:?ANDROID_NDK_HOME must point to the Android NDK}"
api="${ANDROID_NDK_API_LEVEL:-31}"
prebuilt=""
for candidate in "$ndk"/toolchains/llvm/prebuilt/*; do
    if [ -d "$candidate/bin" ]; then
        prebuilt="$candidate"
        break
    fi
done
if [ -z "$prebuilt" ]; then
    echo "no NDK prebuilt toolchain found under $ndk/toolchains/llvm/prebuilt" >&2
    exit 1
fi
cc="$prebuilt/bin/aarch64-linux-android${api}-clang"
cxx="$prebuilt/bin/aarch64-linux-android${api}-clang++"
if [ ! -x "$cc" ] || [ ! -x "$cxx" ]; then
    echo "NDK clang ${api} wrappers not found under $prebuilt/bin" >&2
    exit 1
fi
"""

_COMPILE = _NDK_SETUP + r"""
src="$1"
out="$2"
lang="$3"
shift 3
case "$lang" in
    c|asm) compiler="$cc" ;;
    cxx) compiler="$cxx" ;;
    *)
        echo "unsupported source language: $lang" >&2
        exit 1
        ;;
esac
mkdir -p "$(dirname "$out")"
"$compiler" "$@" -c "$src" -o "$out"
"""

_LINK = _NDK_SETUP + r"""
out="$1"
shift
static_link=0
for arg in "$@"; do
    if [ "$arg" = "-static" ]; then
        static_link=1
    fi
done
extra=()
if [ "$static_link" -eq 1 ]; then
    # NDK ships static libc/libm/libdl archives in the sysroot parent
    # directory while the clang driver searches the API-specific directory.
    extra+=("-L$prebuilt/sysroot/usr/lib/aarch64-linux-android")
fi
mkdir -p "$(dirname "$out")"
"$cxx" -static-libstdc++ "${extra[@]}" "$@" -lm -o "$out"
chmod 755 "$out"
"""

def _nksu_android_binary_impl(ctx):
    srcs = ctx.files.srcs
    include_flags = ["-I" + path for path in ctx.attr.include_dirs]
    define_flags = ["-D" + define for define in ctx.attr.defines]
    mode = ctx.var.get("COMPILATION_MODE", "fastbuild")
    if mode == "opt":
        mode_flags = ["-O3", "-DNDEBUG", "-ffunction-sections", "-fdata-sections"]
    else:
        mode_flags = []
    shared_flags = ["-DANDROID"] + mode_flags + include_flags + define_flags

    objects = []
    for src in srcs:
        extension = src.extension
        if extension == "c":
            lang = "c"
            flags = ctx.attr.cflags
        elif extension in ("cc", "cpp", "cxx"):
            lang = "cxx"
            flags = ctx.attr.cxxflags
        elif extension in ("s", "S"):
            lang = "asm"
            flags = ctx.attr.cflags
        else:
            continue

        obj = ctx.actions.declare_file(
            "_objs/" + src.short_path.replace("../", "external_") + ".o",
        )
        args = ctx.actions.args()
        args.add(src.path)
        args.add(obj.path)
        args.add(lang)
        args.add_all(shared_flags + flags)

        compile_inputs = [src] + [
            f
            for f in srcs
            if f.extension not in ("c", "cc", "cpp", "cxx", "s", "S")
        ]
        ctx.actions.run_shell(
            inputs = compile_inputs,
            outputs = [obj],
            arguments = [args],
            command = _COMPILE,
            mnemonic = "AndroidCompile",
            progress_message = "Compiling %s for %s" % (src.short_path, ctx.label),
            use_default_shell_env = True,
            execution_requirements = {
                "no-sandbox": "1",
            },
        )
        objects.append(obj)

    if not objects:
        fail("no compilable sources for %s" % ctx.label)

    out = ctx.actions.declare_file(ctx.attr.output_name or ctx.label.name)
    linkopts = list(ctx.attr.linkopts)
    if mode == "opt":
        linkopts.append("-Wl,--gc-sections")
    link_args = ctx.actions.args()
    link_args.add(out.path)
    link_args.add_all([obj.path for obj in objects])
    link_args.add_all(linkopts)

    ctx.actions.run_shell(
        inputs = objects,
        outputs = [out],
        arguments = [link_args],
        command = _LINK,
        mnemonic = "AndroidLink",
        progress_message = "Linking %s" % out.short_path,
        use_default_shell_env = True,
        execution_requirements = {
            "no-sandbox": "1",
        },
    )

    return [DefaultInfo(files = depset([out]))]

nksu_android_binary = rule(
    implementation = _nksu_android_binary_impl,
    doc = "Builds an arm64-v8a Android executable with the NDK clang driver.",
    attrs = {
        "srcs": attr.label_list(
            allow_files = True,
            mandatory = True,
            doc = "Sources, headers and extra inputs such as .incbin assets.",
        ),
        "include_dirs": attr.string_list(
            doc = "Workspace-relative include directories passed as -I.",
        ),
        "defines": attr.string_list(
            doc = "Preprocessor defines passed as -D.",
        ),
        "cflags": attr.string_list(
            doc = "Compiler flags for C and assembly sources.",
        ),
        "cxxflags": attr.string_list(
            doc = "Compiler flags for C++ sources.",
        ),
        "linkopts": attr.string_list(
            doc = "Linker/driver flags appended after the object files.",
        ),
        "output_name": attr.string(
            doc = "Output file name; defaults to the target name.",
        ),
    },
)

def _nksu_jni_libs_impl(ctx):
    out = ctx.actions.declare_directory("jniLibs")
    srcs = ctx.files.srcs
    args = ctx.actions.args()
    args.add(out.path)
    args.add_all([src.path for src in srcs])

    ctx.actions.run_shell(
        inputs = srcs,
        outputs = [out],
        arguments = [args],
        command = r"""
set -euo pipefail
out="$1"
shift
mkdir -p "$out/arm64-v8a"
for src in "$@"; do
    dst="$out/arm64-v8a/$(basename "$src")"
    cp -L "$src" "$dst"
    chmod 755 "$dst"
done
""",
        mnemonic = "JniLibs",
        progress_message = "Staging Android jniLibs",
    )

    return [DefaultInfo(files = depset([out]))]

nksu_jni_libs = rule(
    implementation = _nksu_jni_libs_impl,
    doc = "Stages native payloads into a jniLibs/arm64-v8a tree for Gradle.",
    attrs = {
        "srcs": attr.label_list(
            allow_files = True,
            mandatory = True,
            doc = "Native .so payloads to place under jniLibs/arm64-v8a.",
        ),
    },
)
