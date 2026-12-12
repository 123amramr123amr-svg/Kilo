#!/usr/bin/env python3
"""Builds app/src/test/resources/fixtures/mini.apk.

The fixture is a real little APK: a zip whose AndroidManifest.xml is a real
binary AXML document, whose resources.arsc is a real resource table (string
pool + package + type chunks) and whose classes.dex has real dex sections
(string/type/proto/field/method ids, class_defs and class_data).

It is built for the reader that tests use — the dex carries no bytecode, so it
is meant to be parsed, not executed on a device.

Run: python3 tools/make-apk-fixture.py
"""
import hashlib
import struct
import zipfile
import pathlib
import zlib

OUT = pathlib.Path(__file__).resolve().parent.parent / "app/src/test/resources/fixtures/mini.apk"

# Resource references used by the manifest: 0x7f | typeId | entryIndex.
APP_NAME_ID = 0x7F010000   # string/app_name
THEME_ID = 0x7F020000      # style/AppTheme
ICON_ID = 0x7F030000       # drawable/ic_launcher


class Pool:
    def __init__(self):
        self.items = []

    def idx(self, value):
        if value not in self.items:
            self.items.append(value)
        return self.items.index(value)


POOL = Pool()


# --------------------------------------------------------------------- AXML


def element(name, attrs=()):
    """attrs: [(name, kind, value)] with kind in str/int/bool/hex/ref."""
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
        elif kind == "ref":
            raw, typ, data = -1, 0x01, value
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


def string_pool(strings, utf8=False):
    offsets = []
    data = bytearray()
    for value in strings:
        offsets.append(len(data))
        if utf8:
            encoded = value.encode("utf-8")
            # u16 length then u16 byte-length, each one or two bytes.
            def length_bytes(n):
                return struct.pack("<B", n) if n < 0x80 else struct.pack("<BB", (n & 0x7F) | 0x80, n >> 7)
            data += length_bytes(len(value)) + length_bytes(len(encoded)) + encoded + b"\x00"
        else:
            data += struct.pack("<H", len(value)) + value.encode("utf-16le") + b"\x00\x00"
    header_size = 0x1C
    strings_start = header_size + 4 * len(strings)
    body = b"".join(struct.pack("<I", o) for o in offsets) + bytes(data)
    # strings_start already counts the offset table, so the chunk size is the
    # header plus the whole body — not strings_start plus the body again.
    size = header_size + len(body)
    flags = 0x100 if utf8 else 0
    head = struct.pack(
        "<HHIIIIII", 0x0001, header_size, size, len(strings), 0, flags, strings_start, 0,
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
            ("theme", "ref", THEME_ID),
            ("label", "ref", APP_NAME_ID),
            ("icon", "ref", ICON_ID),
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


# --------------------------------------------------------------------- ARSC


def build_arsc():
    """A resource table: one package (0x7f) with string, style and drawable."""
    values = string_pool(["Mini App", "Theme.Mini", "mini_icon"], utf8=True)

    type_pool = string_pool(["string", "style", "drawable"], utf8=True)
    key_pool = string_pool(["app_name", "AppTheme", "ic_launcher"], utf8=True)

    def type_chunk(type_id, entry_index, key_index, value_index):
        config_size = 4
        header_size = 8 + 4 + 4 + 4 + config_size
        entry = struct.pack("<HHI", 8, 0, key_index) + struct.pack("<HBBI", 8, 0, 0x03, value_index)
        entries_start = header_size + 4  # one entry offset
        body = struct.pack("<I", 0) + entry
        size = entries_start + len(entry)
        head = struct.pack("<HHIBBHII", 0x0201, header_size, size, type_id, 0, 0, entry_index + 1, entries_start)
        config = struct.pack("<I", config_size)
        offsets = struct.pack("<I", 0)
        return head + config + offsets + entry

    type_strings = type_chunk(1, 0, 0, 0)   # string/app_name = "Mini App"
    type_styles = type_chunk(2, 0, 1, 1)    # style/AppTheme
    type_drawables = type_chunk(3, 0, 2, 2)  # drawable/ic_launcher

    package_header_size = 288
    package_name = "com.example.mini".encode("utf-16le")
    package_name = package_name + b"\x00" * (256 - len(package_name))
    type_strings_off = package_header_size
    key_strings_off = type_strings_off + len(type_pool)
    body = type_pool + key_pool + type_strings + type_styles + type_drawables
    package_size = package_header_size + len(body)
    package = struct.pack(
        "<HHII", 0x0200, package_header_size, package_size, 0x7F,
    ) + package_name + struct.pack("<IIII", type_strings_off, 3, key_strings_off, 3) + struct.pack("<I", 0)
    package += body

    header_size = 12
    size = header_size + len(values) + len(package)
    return struct.pack("<HHII", 0x0002, header_size, size, 1) + values + package


# ---------------------------------------------------------------------- DEX


def uleb(value):
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return bytes(out)


CLASS_SPECS = [
    {
        "name": "Lcom/example/mini/MainActivity;",
        "super": "Landroid/app/Activity;",
        "access": 0x1,  # public
        "fields": [("counter", "I", 0x2)],
        "methods": [
            ("onCreate", "Landroid/os/Bundle;", "V"),
            ("refresh", None, "V"),
        ],
    },
    {
        "name": "Lcom/example/mini/data/ApiClient;",
        "super": "Ljava/lang/Object;",
        "access": 0x1,
        "fields": [("baseUrl", "Ljava/lang/String;", 0x2)],
        "methods": [("fetchNotes", None, "Ljava/util/List;")],
    },
    {
        "name": "Lcom/example/mini/data/model/Note;",
        "super": "Ljava/lang/Object;",
        "access": 0x1,
        "fields": [("id", "J", 0x1), ("title", "Ljava/lang/String;", 0x1)],
        "methods": [],
    },
]


def build_dex():
    """A dex with real sections and class_data, and no bytecode."""
    strings = set()
    types = set()

    def add_descriptor(descriptor):
        types.add(descriptor)
        strings.add(descriptor)

    def shorty(descriptor):
        return "L" if descriptor.startswith("L") else descriptor

    for spec in CLASS_SPECS:
        add_descriptor(spec["name"])
        add_descriptor(spec["super"])
        for field_name, field_type, _ in spec["fields"]:
            add_descriptor(field_type)
            strings.add(field_name)
        for method_name, parameter, returns in spec["methods"]:
            if parameter:
                add_descriptor(parameter)
            add_descriptor(returns)
            strings.add(method_name)

    protos = []
    for spec in CLASS_SPECS:
        for _, parameter, returns in spec["methods"]:
            key = (parameter, returns)
            if key not in protos:
                protos.append(key)
    for parameter, returns in protos:
        strings.add((shorty(parameter) if parameter else "") + shorty(returns))

    strings.update({"https://api.example.com/v1/notes", "com.example.mini.notes"})
    strings = sorted(strings)
    types = sorted(types)
    string_index = {value: index for index, value in enumerate(strings)}
    string_names = {index: value for value, index in string_index.items()}
    type_index = {value: index for index, value in enumerate(types)}
    proto_index = {key: index for index, key in enumerate(protos)}

    fields = sorted({(type_index[spec["name"]], type_index[field_type], string_index[field_name])
                     for spec in CLASS_SPECS for field_name, field_type, _ in spec["fields"]})
    methods = sorted({(type_index[spec["name"]], proto_index[(parameter, returns)], string_index[method_name])
                      for spec in CLASS_SPECS for method_name, parameter, returns in spec["methods"]})

    header_size = 0x70
    string_ids_off = header_size
    type_ids_off = string_ids_off + 4 * len(strings)
    proto_ids_off = type_ids_off + 4 * len(types)
    field_ids_off = proto_ids_off + 12 * len(protos)
    method_ids_off = field_ids_off + 8 * len(fields)
    class_defs_off = method_ids_off + 8 * len(methods)
    data_off = class_defs_off + 32 * len(CLASS_SPECS)

    string_data = bytearray()
    string_offsets = []
    for value in strings:
        string_offsets.append(data_off + len(string_data))
        encoded = value.encode("utf-8")
        string_data += uleb(len(encoded)) + encoded + b"\x00"

    data = bytearray(string_data)

    # Type lists (method parameters) live in the data section too, so they are
    # written before class_data and their offsets are recorded as we go.
    type_lists = {}

    def type_list(parameters):
        if not parameters:
            return 0
        key = tuple(parameters)
        if key in type_lists:
            return type_lists[key]
        offset = data_off + len(data)
        data.extend(struct.pack("<I", len(parameters)))
        for value in parameters:
            data.extend(struct.pack("<H", value))
        while len(data) % 4:
            data.append(0)
        type_lists[key] = offset
        return offset

    proto_parameters = {}
    for parameter, returns in protos:
        if parameter:
            proto_parameters[(parameter, returns)] = type_list([type_index[parameter]])

    # A couple of real methods with real bytecode, so the disassembler is tested
    # against instructions and not against empty methods.
    def code_item(registers, ins, units):
        offset = data_off + len(data)
        data.extend(struct.pack("<HHHHII", registers, ins, 0, 0, 0, len(units)))
        for unit in units:
            data.extend(struct.pack("<H", unit))
        return offset

    url_index = string_index["https://api.example.com/v1/notes"]
    code_offsets = {
        ("Lcom/example/mini/MainActivity;", "onCreate"):
            code_item(3, 2, [0x001a, url_index, 0x000e]),      # const-string v0, "…"; return-void
        ("Lcom/example/mini/data/ApiClient;", "fetchNotes"):
            code_item(1, 1, [0x0012, 0x0011]),                  # const/4 v0, #0; return-object v0
    }

    class_data_offsets = []
    for spec in CLASS_SPECS:
        class_data_offsets.append(data_off + len(data))
        class_fields = sorted(
            fields.index((type_index[spec["name"]], type_index[field_type], string_index[field_name]))
            for field_name, field_type, _ in spec["fields"]
        )
        class_methods = sorted(
            methods.index((type_index[spec["name"]], proto_index[(parameter, returns)], string_index[method_name]))
            for method_name, parameter, returns in spec["methods"]
        )
        item = bytearray()
        item += uleb(0)                    # static fields
        item += uleb(len(class_fields))    # instance fields
        item += uleb(0)                    # direct methods
        item += uleb(len(class_methods))   # virtual methods
        previous = 0
        for index in class_fields:
            item += uleb(index - previous) + uleb(0x2)
            previous = index
        previous = 0
        for index in class_methods:
            _, _, name_index = methods[index]
            method_name = string_names[name_index]
            code_offset = code_offsets.get((spec["name"], method_name), 0)
            item += uleb(index - previous) + uleb(0x1) + uleb(code_offset)
            previous = index
        data += item

    body = bytearray()
    for offset in string_offsets:
        body += struct.pack("<I", offset)
    for descriptor in types:
        body += struct.pack("<I", string_index[descriptor])
    for parameter, returns in protos:
        shorty_text = (shorty(parameter) if parameter else "") + shorty(returns)
        body += struct.pack(
            "<III", string_index[shorty_text], type_index[returns],
            proto_parameters.get((parameter, returns), 0),
        )
    for class_idx, type_idx, name_idx in fields:
        body += struct.pack("<HHI", class_idx, type_idx, name_idx)
    for class_idx, proto_idx, name_idx in methods:
        body += struct.pack("<HHI", class_idx, proto_idx, name_idx)
    for spec, class_data_off in zip(CLASS_SPECS, class_data_offsets):
        body += struct.pack(
            "<IIIIIIII",
            type_index[spec["name"]], spec["access"], type_index[spec["super"]],
            0, 0xFFFFFFFF, 0, class_data_off, 0,
        )
    body += data

    file_size = header_size + len(body)
    header = bytearray(header_size)
    header[0:8] = b"dex\n035\x00"
    struct.pack_into("<I", header, 0x20, file_size)
    struct.pack_into("<I", header, 0x24, header_size)
    struct.pack_into("<I", header, 0x28, 0x12345678)
    struct.pack_into("<II", header, 0x38, len(strings), string_ids_off)
    struct.pack_into("<II", header, 0x40, len(types), type_ids_off)
    struct.pack_into("<II", header, 0x48, len(protos), proto_ids_off)
    struct.pack_into("<II", header, 0x50, len(fields), field_ids_off)
    struct.pack_into("<II", header, 0x58, len(methods), method_ids_off)
    struct.pack_into("<II", header, 0x60, len(CLASS_SPECS), class_defs_off)
    struct.pack_into("<II", header, 0x68, len(data), data_off)

    dex = bytes(header) + bytes(body)
    signature = hashlib.sha1(dex[32:]).digest()
    dex = dex[:12] + signature + dex[32:]
    checksum = zlib.adler32(dex[12:]) & 0xFFFFFFFF
    dex = dex[:8] + struct.pack("<I", checksum) + dex[12:]
    return dex


manifest = build_manifest()
arsc = build_arsc()
dex = build_dex()

OUT.parent.mkdir(parents=True, exist_ok=True)
with zipfile.ZipFile(OUT, "w", zipfile.ZIP_DEFLATED) as apk:
    apk.writestr("AndroidManifest.xml", manifest)
    apk.writestr("classes.dex", dex)
    apk.writestr("resources.arsc", arsc)
    apk.writestr("lib/arm64-v8a/libmini.so", b"\x7fELF" + b"\x00" * 60)
    apk.writestr("res/raw/note.txt", b"hello from the fixture")
    apk.writestr("META-INF/CERT.RSA", b"not a real certificate")
print("wrote", OUT, OUT.stat().st_size, "bytes")
