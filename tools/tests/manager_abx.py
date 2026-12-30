#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Host tests for the package reader using synthetic Android binary XML."""
import argparse
import ctypes as c
import hashlib
from pathlib import Path
import struct
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[2]
FOUND, ABSENT, MALFORMED = range(3)
pin = hashlib.sha256(b"signer").digest()


class Package(c.Structure):
    _fields_ = [("name", c.c_char * 256), ("uid", c.c_uint32), ("has_uid", c.c_bool)]


@c.CFUNCTYPE(c.c_bool, c.c_void_p, c.c_size_t, c.c_void_p)
def match(data, length, ctx):
    return hashlib.sha256(c.string_at(data, length)).digest() == pin


def document(entries, root=b"packages"):
    buf = bytearray(b"ABX\0\x10")
    strings = []

    def binary(value):
        return struct.pack(">H", len(value)) + value

    def token(event, name):
        buf.append(event)
        if name in strings:
            buf.extend(struct.pack(">H", strings.index(name)))
        else:
            strings.append(name)
            buf.extend(b"\xff\xff" + binary(name))

    token(0x32, root)
    for name, uid, shared, cert in entries:
        token(0x32, b"package")
        token(0x2f, b"name")
        buf.extend(binary(name))
        for key, value in [(b"userId", uid), (b"sharedUserId", shared)]:
            if value is not None:
                token(0x6f, key)
                buf.extend(struct.pack(">I", value))
        token(0x32, b"sigs")
        token(0x32, b"cert")
        token(0x4f, b"key")
        buf.extend(binary(cert))
        for tag in [b"cert", b"sigs", b"package"]:
            token(0x33, tag)
    token(0x33, root)
    buf.append(0x11)
    return bytes(buf)


def test(directory, device):
    global pin
    headers = directory / "linux"
    headers.mkdir()
    (headers / "types.h").write_text("""
#include <stdbool.h>
#include <stdint.h>
#include <stddef.h>
typedef uint8_t u8;
typedef uint16_t u16;
typedef uint32_t u32;
typedef uint64_t u64;
""")
    (headers / "string.h").write_text("#include <string.h>\n")
    (headers / "slab.h").write_text("""
#include <stdlib.h>
#define kcalloc(n,s,g) calloc(n,s)
#define krealloc(p,s,g) realloc(p,s)
#define kfree free
""")
    lib = directory / "abx.so"
    subprocess.run(["clang", "-shared", "-fPIC", "-Wall", "-Wextra", "-Werror",
                    "-I", directory, "-I", ROOT / "kernel", ROOT / "kernel/manager/abx.c",
                    "-o", lib], check=True)
    scan = c.CDLL(str(lib)).abx_find_package_by_cert
    scan.argtypes = [c.c_char_p, c.c_size_t, type(match), c.c_void_p, c.POINTER(Package)]
    pkg = Package()

    def check(data, expected):
        assert scan(data, len(data), match, None, c.byref(pkg)) == expected
        if expected != FOUND:
            assert not pkg.has_uid and not pkg.name

    other = (b"other", 10123, None, b"wrong")
    manager = (b"manager", 10456, None, b"signer")
    valid = document([other, manager])
    check(valid, FOUND)
    assert pkg.name == b"manager" and pkg.has_uid and pkg.uid == 10456
    check(document([(b"renamed", 10456, 10789, b"signer")]), FOUND)
    assert pkg.uid == 10789
    check(document([other]), ABSENT)
    check(document([]), ABSENT)
    check(document([manager], b"other"), MALFORMED)
    check(valid + b"\0", MALFORMED)
    check(valid[:-3] + b"\xff\xfe\x11", MALFORMED)
    for end in range(len(valid)):
        check(valid[:end], MALFORMED)

    if device:
        fingerprint, name, uid = device
        pin = bytes.fromhex(fingerprint)
        assert len(pin) == 32
        data = sys.stdin.buffer.read()
        check(data, FOUND)
        assert pkg.name == name.encode() and pkg.has_uid and pkg.uid == int(uid)
        print(f"Verified {name} UID {uid} in {len(data)} bytes of ABX")
        pin = bytes(32)
        check(data, ABSENT)
        check(data[:-1], MALFORMED)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--device", nargs=3, metavar=("SHA256", "PACKAGE", "UID"),
                        help="also check packages.xml from stdin against installed APK metadata")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as tmp:
        test(Path(tmp), args.device)
    print("Manager ABX tests passed")
