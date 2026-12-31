# SPDX-License-Identifier: GPL-3.0-or-later

"""Generates the C++ ncore version source from the Bazel workspace status."""

_VERSION_SCRIPT = r"""#!/usr/bin/env bash
set -euo pipefail
status="$1"
output="$2"

count=""
name=""
while IFS=' ' read -r key value; do
    case "$key" in
        STABLE_NKSU_GIT_COMMIT_COUNT) count="$value" ;;
        STABLE_NKSU_GIT_DESCRIBE) name="$value" ;;
    esac
done < "$status"

code=0
version_name="0.0.0"
if [ -n "$count" ] && [ -n "$name" ]; then
    code=$((30000 + count))
    version_name="${name#v}"
fi
cert="${NKSU_MANAGER_CERTHASH:-}"
escape() {
    printf '%s' "$1" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g'
}
version_name="$(escape "$version_name")"
cert="$(escape "$cert")"

mkdir -p "$(dirname "$output")"
cat > "$output" <<EOF
#include <cstddef>
namespace nc {
const char *version_name() { return "$version_name"; }
int version_code() { return $code; }
const char *manager_cert_hash() { return "$cert"; }
const char *full_version() { return "$version_name (uapi: 5)"; }
} // namespace nc
EOF
"""

def _ncore_version_source_impl(ctx):
    script = ctx.actions.declare_file(ctx.label.name + "_version.sh")
    ctx.actions.write(output = script, content = _VERSION_SCRIPT, is_executable = True)
    output = ctx.actions.declare_file("ncore_version.cpp")
    ctx.actions.run(
        executable = script,
        inputs = [ctx.info_file],
        outputs = [output],
        arguments = [ctx.info_file.path, output.path],
        mnemonic = "NcoreVersion",
        progress_message = "Generating ncore version source",
        use_default_shell_env = True,
        execution_requirements = {"no-sandbox": "1"},
    )
    return [DefaultInfo(files = depset([output]))]

ncore_version_source = rule(
    implementation = _ncore_version_source_impl,
    doc = "Generates ncore's C++ version metadata source from workspace status.",
)
