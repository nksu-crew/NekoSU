#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Append an RSA-4096/SHA-256 signature to a native payload.  libncore.so,
# libsu.so and libresetprop.so are verified by the kernel after verification
# of the manager/ncore signing chain, so keep this in sync with
# kernel/ncore/signature.c.
set -euo pipefail

bin="${1:?usage: sign_binary.sh <binary> [debug-flag]}"
debug_flag="${2:-${NKSU_DEBUG_FLAG:-y}}"
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

if [ "${debug_flag}" = "n" ]; then
    key="${repo_root}/tools/signing/signing_key.pem"
else
    key="${repo_root}/tools/signing/debug_signing_key.pem"
fi

if [ ! -f "${key}" ]; then
    echo "warning: signing material ${key} missing; ${bin} stays unsigned" >&2
    exit 0
fi

if grep -q 'ENCRYPTED' "${key}" && [ -z "${SIGNING_PASSWORD:-}" ]; then
    echo "warning: signing key is encrypted but SIGNING_PASSWORD is unset; ${bin} stays unsigned" >&2
    exit 0
fi

sig="$(mktemp "${TMPDIR:-/tmp}/nksu.sig.XXXXXX")"
trap 'rm -f "${sig}"' EXIT
if grep -q 'ENCRYPTED' "${key}"; then
    openssl dgst -sha256 -sign "${key}" \
        -passin env:SIGNING_PASSWORD -out "${sig}" "${bin}"
else
    openssl dgst -sha256 -sign "${key}" -out "${sig}" "${bin}"
fi
size="$(stat -c%s "${sig}")"
if [ "${size}" -ne 512 ]; then
    echo "expected a 512-byte RSA-4096 signature, got ${size}; check SIGNING_KEY" >&2
    exit 1
fi
cat "${sig}" >> "${bin}"
echo "signed $(basename "${bin}")"
