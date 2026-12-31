# SPDX-License-Identifier: GPL-3.0-or-later

"""Bazel wrapper that delegates manager APK builds to the Gradle project in manager/."""

def _neko_gradle_build_impl(ctx):
    outputs = []
    copies = []
    for spec in ctx.attr.outputs:
        dest, sep, sources = spec.partition("=")
        if not sep or not dest or not sources:
            fail("invalid output mapping '%s' (expected destination=source[|source...])" % spec)
        out = ctx.actions.declare_file(dest)
        outputs.append(out)
        copies.append((out, sources.split("|")))

    jni_libs = ctx.attr.jni_libs[DefaultInfo].files.to_list()
    if len(jni_libs) != 1:
        fail("jni_libs must provide exactly one tree artifact, got %d" % len(jni_libs))
    jni_libs_dir = jni_libs[0]

    args = ctx.actions.args()
    args.add(ctx.attr.task)
    args.add(jni_libs_dir.path)
    args.add(str(len(copies)))
    for out, sources in copies:
        args.add(out.path)
        args.add(str(len(sources)))
        for source in sources:
            args.add(source)

    ctx.actions.run_shell(
        inputs = ctx.files.srcs + [jni_libs_dir],
        outputs = outputs,
        arguments = [args],
        command = r"""
set -euo pipefail
task="$1"
jni_libs="$2"
shift 2
count="$1"
shift

root_dir="$PWD"
case "$jni_libs" in
    /*) jni_libs_dir="$jni_libs" ;;
    *) jni_libs_dir="$root_dir/$jni_libs" ;;
esac

cd manager
sh ./gradlew --no-daemon "-PnksuJniLibsDir=$jni_libs_dir" "$task"

i=0
while [ "$i" -lt "$count" ]; do
    out="$1"
    shift
    n="$1"
    shift
    found=""
    j=0
    while [ "$j" -lt "$n" ]; do
        src="$1"
        shift
        if [ -z "$found" ] && [ -f "$src" ]; then
            found="$src"
        fi
        j=$((j + 1))
    done
    if [ -z "$found" ]; then
        echo "missing Gradle output for $out" >&2
        exit 1
    fi
    mkdir -p "$(dirname "$root_dir/$out")"
    cp "$found" "$root_dir/$out"
    i=$((i + 1))
done
""",
        mnemonic = "GradleManager",
        progress_message = "Building manager artifact with Gradle (%s)" % ctx.attr.task,
        use_default_shell_env = True,
        execution_requirements = {
            "no-sandbox": "1",
        },
    )

    return [DefaultInfo(files = depset(outputs))]

neko_gradle_build = rule(
    implementation = _neko_gradle_build_impl,
    doc = "Runs a Gradle task in manager/ and copies the selected outputs into Bazel outputs.",
    attrs = {
        "srcs": attr.label_list(
            allow_files = True,
            mandatory = True,
            doc = "Manager Gradle project sources and shared build support files.",
        ),
        "task": attr.string(
            mandatory = True,
            doc = "Gradle task to run from the manager/ root, for example :app:assembleRelease.",
        ),
        "outputs": attr.string_list(
            mandatory = True,
            doc = "Output mappings destination=source[|source...] relative to manager/.",
        ),
        "jni_libs": attr.label(
            mandatory = True,
            providers = [DefaultInfo],
            doc = "Bazel jniLibs tree artifact consumed by Gradle.",
        ),
    },
)
