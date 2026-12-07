#!/usr/bin/env python3
"""Builds app/src/test/resources/fixtures/mini.apk.

The fixture is a real little APK (a zip) whose AndroidManifest.xml is a real
binary AXML document, so ApkInspector is tested against the format it meets on a
phone instead of against a hand-written mock.
Run: python3 tools/make-apk-fixture.py
"""
import struct
import zipfile
import pathlib

OUT = pathlib.Path(__file__).resolve().parent.parent / "app/src/test/resources/fixtures/mini.apk"

CLASSES = [
    "com/example/mini/MainActivity",
    "com/example/mini/ui/HomeScreen",
    "com/example/mini/data/ApiClient",
    "com/example/mini/data/model/Note",
]


class Pool:
    def __init__(self):
        self.items = []

    def idx(self, value):
        if value not in self.items:
            self.items.append(value)
        return self.items.index(value)


POOL = Pool()


def element(name, attrs=()):
    """attrs: [(name, kind, value)] with kind in str/int/bool/hex."""
    name_i = POOL.idx(name)
    records = bytearray()
    for attr_name, kind, value in attrs:
        attr_i = POOL.idx(attr_name)
        if kind == "str":
            raw, typ, data = POOL.idx(value), 0x03, POOL.idx(value)
        elif kind == "int":
            raw, typ, data = -1, 0x10, value & 0xFFFFFFFF
        elif kind == "bool":
            raw, typ, data = -1, 0x12, 1 if value else 0
        elif kind == "hex":
            raw, typ, data = -1, 0x11, value
        else:
            raise ValueError(kind)
        records += struct.pack("<iIiHBBI", -1, attr_i, raw, 8, 0, typ, data)
    size = 16 + 20 + len(records)
    head = struct.pack(
        "<HHIIIiIHHHHHH", 0x0102, 16, size, 1, 0xFFFFFFFF, -1, name_i,
        20, 20, len(attrs), 0, 0, 0,
    )
    return head + bytes(records)


def end(name):
    head = struct.pack("<HHIII", 0x0103, 16, 24, 1, 0xFFFFFFFF)
    return head + struct.pack("<iI", -1, POOL.idx(name))


def string_pool(strings):
    offsets = []
    data = bytearray()
    for value in strings:
        offsets.append(len(data))
        data += struct.pack("<H", len(value)) + value.encode("utf-16le") + b"\x00\x00"
    header_size = 0x1C
    strings_start = header_size + 4 * len(strings)
    body = b"".join(struct.pack("<I", o) for o in offsets) + bytes(data)
    # strings_start already counts the offset table, so the chunk size is the
    # header plus the whole body — not strings_start plus the body again.
    size = header_size + len(body)
    head = struct.pack(
        "<HHIIIIII", 0x0001, header_size, size, len(strings), 0, 0, strings_start, 0,
    )
    return head + body


def build_manifest():
    nodes = b"".join([
        element("manifest", [
            ("versionCode", "int", 7),
            ("versionName", "str", "1.2"),
            ("compileSdkVersion", "int", 34),
            ("package", "str", "com.example.mini"),
        ]),
        element("uses-sdk", [("minSdkVersion", "int", 24), ("targetSdkVersion", "int", 34)]),
        element("uses-permission", [("name", "str", "android.permission.INTERNET")]),
        end("uses-permission"),
        element("uses-permission", [("name", "str", "android.permission.CAMERA")]),
        end("uses-permission"),
        element("application", [
            ("theme", "hex", 0x7F090000),
            ("label", "str", "Mini App"),
            ("allowBackup", "bool", False),
        ]),
        element("activity", [
            ("name", "str", "com.example.mini.MainActivity"),
            ("exported", "bool", True),
        ]),
        element("action", [("name", "str", "android.intent.action.MAIN")]),
        end("action"),
        end("activity"),
        element("service", [
            ("name", "str", "com.example.mini.SyncService"),
            ("exported", "bool", False),
        ]),
        end("service"),
        element("receiver", [
            ("name", "str", "com.example.mini.BootReceiver"),
            ("exported", "bool", True),
        ]),
        end("receiver"),
        element("provider", [
            ("name", "str", "com.example.mini.NotesProvider"),
            ("authorities", "str", "com.example.mini.notes"),
        ]),
        end("provider"),
        end("application"),
        end("manifest"),
    ])
    pool_bytes = string_pool(POOL.items)
    res_map = struct.pack("<HHI", 0x0180, 8, 8 + 4 * len(POOL.items))
    res_map += b"".join(struct.pack("<I", i) for i in range(len(POOL.items)))
    total = 8 + len(pool_bytes) + len(res_map) + len(nodes)
    return struct.pack("<HHI", 0x0003, 8, total) + pool_bytes + res_map + nodes


manifest = build_manifest()

dex = bytearray(b"dex\n035\x00") + bytearray(104)
for name in CLASSES:
    dex += b"L" + name.encode() + b";\x00"
dex += b"https://api.example.com/v1/notes\x00"
dex += b"com.example.mini.notes\x00"

OUT.parent.mkdir(parents=True, exist_ok=True)
with zipfile.ZipFile(OUT, "w", zipfile.ZIP_DEFLATED) as apk:
    apk.writestr("AndroidManifest.xml", manifest)
    apk.writestr("classes.dex", bytes(dex))
    apk.writestr("lib/arm64-v8a/libmini.so", b"\x7fELF" + b"\x00" * 60)
    apk.writestr("res/raw/note.txt", b"hello from the fixture")
    apk.writestr("META-INF/CERT.RSA", b"not a real certificate")
print("wrote", OUT, OUT.stat().st_size, "bytes")
