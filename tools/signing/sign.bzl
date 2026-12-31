# SPDX-License-Identifier: GPL-3.0-or-later

"""Sign NekoSU native payloads by appending the RSA-4096 SHA-256 signature."""

def _nksu_signed_binary_impl(ctx):
    src = ctx.file.src
    material = ctx.files.signing_material
    scripts = [f for f in material if f.basename == "sign_binary.sh"]
    if not scripts:
        fail("signing_material must include tools/signing/sign_binary.sh")

    out = ctx.actions.declare_file(ctx.attr.output_name or ctx.label.name)
    args = ctx.actions.args()
    args.add(src.path)
    args.add(out.path)
    args.add(scripts[0].path)

    ctx.actions.run_shell(
        inputs = [src] + material,
        outputs = [out],
        arguments = [args],
        command = r"""
set -euo pipefail
src="$1"
out="$2"
script="$3"
cp "$src" "$out"
chmod 755 "$out"
bash "$script" "$out" "${NKSU_DEBUG_FLAG:-y}"
""",
        mnemonic = "SignBinary",
        progress_message = "Signing " + out.short_path,
        use_default_shell_env = True,
        execution_requirements = {
            "no-sandbox": "1",
        },
    )

    return [DefaultInfo(files = depset([out]))]

nksu_signed_binary = rule(
    implementation = _nksu_signed_binary_impl,
    doc = "Copies a native payload and appends its RSA-4096 SHA-256 signature when signing material is available.",
    attrs = {
        "src": attr.label(
            allow_single_file = True,
            mandatory = True,
            doc = "Built binary to sign.",
        ),
        "output_name": attr.string(
            doc = "Output file name; defaults to the target name.",
        ),
        "signing_material": attr.label(
            allow_files = True,
            mandatory = True,
            doc = "Filegroup holding sign_binary.sh and the debug/release signing keys.",
        ),
    },
)
