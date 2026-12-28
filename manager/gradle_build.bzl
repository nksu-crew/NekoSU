# SPDX-License-Identifier: GPL-3.0-or-later

"""Bazel wrapper that delegates manager builds to the Gradle project in manager/."""

def _group_name(dest):
    return dest.replace(".", "_").replace("/", "_").replace("-", "_")

def _neko_gradle_build_impl(ctx):
    outputs = []
    copies = []
    groups = {}
    for spec in ctx.attr.outputs:
        dest, sep, sources = spec.partition("=")
        if not sep or not dest or not sources:
            fail("invalid output mapping '%s' (expected destination=source[|source...])" % spec)
        out = ctx.actions.declare_file(dest)
        outputs.append(out)
        copies.append((out, sources.split("|")))
        groups[_group_name(dest)] = depset([out])

    args = ctx.actions.args()
    args.add(ctx.attr.task)
    args.add(str(len(copies)))
    for out, sources in copies:
        args.add(out.path)
        args.add(str(len(sources)))
        for source in sources:
            args.add(source)

    ctx.actions.run_shell(
        inputs = ctx.files.srcs,
        outputs = outputs,
        arguments = [args],
        command = r"""
set -euo pipefail
task="$1"
shift
count="$1"
shift

root_dir="$PWD"
cd manager
sh ./gradlew --no-daemon "$task"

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

    return [
        DefaultInfo(files = depset(outputs)),
        OutputGroupInfo(**groups),
    ]

def _neko_gradle_artifact_impl(ctx):
    bundle = ctx.attr.bundle[OutputGroupInfo]
    group = getattr(bundle, ctx.attr.group, None)
    if group == None:
        fail("output group '%s' not found in %s" % (ctx.attr.group, ctx.attr.bundle.label))
    files = group.to_list()
    if len(files) != 1:
        fail("output group '%s' has %d files, expected 1" % (ctx.attr.group, len(files)))
    ctx.actions.symlink(
        output = ctx.outputs.out,
        target_file = files[0],
    )
    return [DefaultInfo(files = depset([ctx.outputs.out]))]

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
    },
)

neko_gradle_artifact = rule(
    implementation = _neko_gradle_artifact_impl,
    doc = "Exposes one output from a neko_gradle_build bundle under its own target name.",
    attrs = {
        "bundle": attr.label(
            mandatory = True,
            providers = [OutputGroupInfo],
            doc = "neko_gradle_build bundle target.",
        ),
        "group": attr.string(
            mandatory = True,
            doc = "Output group name (destination with '.' and '/' replaced by '_').",
        ),
    },
    outputs = {"out": "%{name}"},
)
