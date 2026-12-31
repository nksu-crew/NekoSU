"""Run with python3 ramdisk.py /path/to/libncore.so and system liblz4."""
import ctypes as c
import gzip
import os
from pathlib import Path
import struct
import subprocess
import sys
import tempfile

lz4 = c.CDLL("liblz4.so")
legacy = bytes.fromhex("02214c18")
frame = bytes.fromhex("04224d18607073")


def word(n):
    return struct.pack("<I", n)


def patch(image, module, wrapper, output):
    result = subprocess.run(
        [
            sys.argv[1],
            "init-boot",
            "patch",
            image.decode(),
            module.decode(),
            wrapper.decode(),
            output.decode(),
        ],
        capture_output=True,
        text=True,
    )
    return result.returncode, result.stderr


def number(data, pos):
    return struct.unpack_from("<I", data, pos)[0]


def entry(name, data):
    fields = (1, 0o100755, 0, 0, 1, 0, len(data), 0, 0, 0, 0, len(name)+1, 0)
    header = b"070701" + b"".join(b"%08x" % n for n in fields)
    return header + name + bytes(1 + (-(111+len(name)) % 4)) + data + bytes(-len(data) % 4)


def unpack(data, kind):
    if kind == "raw":
        return data
    if kind == "gzip":
        return gzip.decompress(data)
    magic = frame if kind == "frame" else legacy
    assert data.startswith(magic)
    pos = len(magic)
    end = len(data) - (4 if kind in ("frame", "lg") else 0)
    result = bytearray()
    buf = c.create_string_buffer(8 << 20)
    while pos < end:
        size = number(data, pos)
        pos += 4
        if size >> 31:
            assert kind == "frame"
            size &= 0x7fffffff
            result.extend(data[pos:pos+size])
        else:
            n = lz4.LZ4_decompress_safe(data[pos:pos+size], buf, size, len(buf))
            assert n > 0
            result.extend(buf.raw[:n])
        pos += size
    assert pos == end
    if kind == "lg":
        assert number(data, end) == len(result)
    if kind == "frame":
        assert number(data, end) == 0
    return result


def check(version, kind, disk):
    header = bytearray(4096)
    header[:8] = b"ANDROID!"
    header[12:16] = word(len(disk))
    header[20:24] = word(1580 if version == 3 else 1584)
    header[40:44] = word(version)
    image = header + disk
    for wrapper in (b"first", b"second"):
        Path("input").write_bytes(image)
        Path("wrapper").write_bytes(wrapper)
        rc, error = patch(b"input", b"module", b"wrapper", b"output")
        if kind == "broken":
            assert rc != 0 and "LZ4" in error
            return
        assert rc == 0, error
        image = Path("output").read_bytes()
        size = number(image, 12)
        assert len(image) == 4096 + ((size+4095)//4096)*4096
        data = unpack(image[4096:4096+size], kind)
        files = {}
        pos = 0
        while True:
            assert data[pos:pos+6] == b"070701"
            length = int(data[pos+54:pos+62], 16)
            stop = pos + 110 + int(data[pos+94:pos+102], 16)
            name = bytes(data[pos+110:stop-1])
            if name == b"TRAILER!!!":
                break
            start = (stop+3) & ~3
            assert name not in files
            files[name] = data[start:start+length]
            pos = (start+length+3) & ~3
        assert files == {b"init": wrapper, b"init.real": b"stock",
                         b"nksu.ko": module, b"nksu.preinit": b"1\n"}


raw = entry(b"init", b"stock") + entry(b"TRAILER!!!", b"")
buf = c.create_string_buffer(512)
n = lz4.LZ4_compress_default(raw, buf, len(raw), len(buf))
assert n > 0
block = word(n) + buf.raw[:n]
module = bytes(9 << 20)
with tempfile.TemporaryDirectory() as tmp:
    os.chdir(tmp)
    Path("module").write_bytes(module)
    for version in (3, 4):
        check(version, "legacy", legacy + block)
        check(version, "lg", legacy + block + word(len(raw)))
        check(version, "frame", frame + block + word(0))
        check(version, "gzip", gzip.compress(raw))
        check(version, "raw", raw)
        check(version, "broken", legacy + block + word(12345))
    os.chdir("..")
print("Ramdisk tests passed")
