"""Static audit for unminified Alarmin APKs. Run apksigner and zipalign separately."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import struct
import sys
import zipfile
import zlib

PAGE = 16 * 1024
APP = b"Lcom/omrade/alarmin/"
OLD = (b"com.gmail.sikambr.alarmius", b"com/gmail/sikambr/alarmius")
ABI = {"armeabi-v7a": (1, 40), "arm64-v8a": (2, 183), "x86": (1, 3), "x86_64": (2, 62)}
# Verify real method bodies in the integrated core and both shells. The old
# compile-only Java contracts used native/abstract members or throwing stubs.
REQUIRED = {
    "RouterActivity": "onCreate",
    "UiSettings": "applyIcon switchTo",
    "MainActivity": "onCreate",
    "settings/SettingsActivity": "onCreate",
    "alarms/AlarmInfoActivity": "onCreate",
    "alarms/AlarmAlertActivity": "onCreate",
    "alarms/AlarmAlertService": "onStartCommand tryStartAlertExternal",
    "alarms/AlarmInfo": "getContentValues saveEditor saveEx activateOnSave",
    "alarms/AlarmReceiver": "updateAll",
    "alarms/DirectBoot": "beginWrite",
    "AlarmVibrationPattern": "preview beginAlert ring",
    "PlatformAlarm": "refreshUpcoming",
    "RepeatData": "nextAlarm",
    "database/DatabaseProvider": "query insert update",
    "database/DatabaseSnapshots": "saveAlarm prepareDocument exportToDocument",
    "events/EventStore": "save list",
    "events/EventsFragment": "onCreateView",
    "tasks/TaskInfo": "saveEx",
    "expressive/ExpressiveMainActivity": "onCreate",
    "expressive/ClassicRhythmActivity": "onCreate",
    "expressive/RingControls$Stop": "performClick",
    "expressive/AlarmsScreenKt": "AlarmsScreen",
    "expressive/EventsScreenKt": "EventsScreen",
    "expressive/TasksScreenKt": "TasksScreen",
    "expressive/ModernSettingsScreenKt": "SettingsScreen",
    "expressive/ModernDatabaseScreenKt": "DatabaseScreen",
    "expressive/RhythmEditorKt": "RhythmEditor",
}


def check(condition, message):
    if not condition:
        raise ValueError(message)


def uleb(data, pos):
    value = 0
    for shift in range(0, 35, 7):
        byte = data[pos]
        pos += 1
        value |= (byte & 127) << shift
        if byte < 128:
            check(value <= 0xffffffff, "ULEB128 overflow")
            return value, pos
    raise ValueError("Invalid ULEB128")


def audit_dex(data, classes, app_classes):
    def uint(pos):
        return struct.unpack_from("<I", data, pos)[0]

    check(data[:8] in (b"dex\n035\0", b"dex\n037\0", b"dex\n038\0"), "DEX format incompatible with API 26")
    check(uint(32) == len(data) and uint(36) == 112 and uint(40) == 0x12345678, "Invalid DEX header")
    check(hashlib.sha1(data[32:]).digest() == data[12:32], "DEX SHA-1 mismatch")
    check(zlib.adler32(data[12:]) == uint(8), "DEX Adler-32 mismatch")
    check(uint(104) + uint(108) == len(data), "Invalid DEX data section")
    check(uint(108) <= uint(52) < len(data), "Invalid DEX map offset")
    for pos, stride in ((56, 4), (64, 4), (72, 12), (80, 8), (88, 8), (96, 32)):
        count, start = struct.unpack_from("<II", data, pos)
        check((not count and not start) or (start >= 112 and start % 4 == 0 and
              start + count * stride <= uint(108)), "Invalid DEX index table")

    def string(index):
        check(index < uint(56), "Invalid DEX string index")
        offset = uint(uint(60) + 4 * index)
        _, start = uleb(data, offset)
        return data[start:data.index(0, start)]

    def implementations(owner, data_off):
        if not data_off:
            return set()
        counts = []
        pos = data_off
        for _ in range(4):
            value, pos = uleb(data, pos)
            counts.append(value)
        for _ in range(2 * sum(counts[:2])):
            _, pos = uleb(data, pos)
        bodies = set()
        for count in counts[2:]:  # direct and virtual methods have independent indexes
            index = 0
            for _ in range(count):
                delta, pos = uleb(data, pos)
                flags, pos = uleb(data, pos)
                code, pos = uleb(data, pos)
                index += delta
                check(index < uint(88), "Bad DEX method index")
                entry = uint(92) + 8 * index
                check((uint(entry) & 0xffff) == owner, "Wrong method owner")
                check(not flags & 0x100, "Unexpected native method in Alarmin")
                if flags & 0x400:  # genuine abstract interface
                    check(code == 0, "Abstract method with code")
                    continue
                check(code >= uint(108) and code % 4 == 0 and uint(code + 12) > 0 and
                      code + 16 + 2 * uint(code + 12) <= len(data), "Missing or truncated code item")
                name = string(uint(entry + 4)).decode("utf-8", "replace")
                bodies.add(name)
        return bodies

    before = len(app_classes)
    for i in range(uint(96)):
        pos = uint(100) + 32 * i
        owner = uint(pos)
        check(owner < uint(64), "Invalid DEX class index")
        descriptor = string(uint(uint(68) + owner * 4))
        check(descriptor.startswith(b"L") and descriptor.endswith(b";"), "Invalid class descriptor")
        check(descriptor not in classes, f"Duplicate class {descriptor!r}")
        classes.add(descriptor)
        if descriptor.startswith(APP):
            name = descriptor[len(APP):-1].decode("utf-8", "replace")
            app_classes[name] = implementations(owner, uint(pos + 24))
    return {"version": data[4:7].decode(), "bytes": len(data), "classes": uint(96),
            "alarminClasses": len(app_classes) - before, "sha1": data[12:32].hex(),
            "adler32": f"{uint(8):08x}"}


def audit_elf(data, abi):
    check(abi in ABI, f"Unrecognized ABI {abi}")
    kind, machine = ABI[abi]
    check(data[:7] == b"\x7fELF" + bytes((kind, 1, 1)), "Unexpected ELF magic, class or encoding")
    check(struct.unpack_from("<HH", data, 16) == (3, machine), "Wrong ELF type or architecture")
    is64 = kind == 2
    table = struct.unpack_from("<Q" if is64 else "<I", data, 32 if is64 else 28)[0]
    size, count = struct.unpack_from("<HH", data, 54 if is64 else 42)
    check(size == (56 if is64 else 32) and table + size * count <= len(data), "Invalid ELF program table")
    segments = []
    for pos in range(table, table + size * count, size):
        if is64:
            tag, _, offset, addr, _, filesz, memsz, align = struct.unpack_from("<IIQQQQQQ", data, pos)
        else:
            tag, offset, addr, _, filesz, memsz, _, align = struct.unpack_from("<8I", data, pos)
        if tag == 1:  # PT_LOAD
            check(filesz <= memsz and offset + filesz <= len(data), "Invalid PT_LOAD range")
            check(align >= PAGE and (align & (align - 1)) == 0 and (addr - offset) % align == 0,
                  f"PT_LOAD incompatible with 16 KiB pages ({abi})")
            segments.append(align)
    check(segments, "No loadable ELF segments")
    return segments


def data_offset(stream, entry):
    # The central directory can omit the padding present in the local extra field.
    stream.seek(entry.header_offset)
    header = stream.read(30)
    check(header[:4] == b"PK\x03\x04", "Bad ZIP local header")
    name_size, extra_size = struct.unpack_from("<HH", header, 26)
    return entry.header_offset + 30 + name_size + extra_size


def audit(path):
    dex, native, applications = {}, {}, {}
    classes = set()
    with path.open("rb") as stream, zipfile.ZipFile(stream) as archive:
        entries = archive.infolist()
        names = {entry.filename for entry in entries}
        check(len(names) == len(entries), "Duplicate ZIP entries")
        check({"AndroidManifest.xml", "resources.arsc", "classes.dex"} <= names, "Incomplete APK")
        for entry in entries:
            name = entry.filename
            check(not name.startswith("/") and ".." not in name.split("/") and "\\" not in name, "Unsafe ZIP path")
            data = archive.read(entry)
            check(len(data) == entry.file_size and zlib.crc32(data) == entry.CRC, f"ZIP CRC mismatch {name}")
            check(not any(token in data or token.decode().encode("utf-16le") in data or token in name.encode()
                          for token in OLD), f"Old application package in {name}")
            stored = entry.compress_type == zipfile.ZIP_STORED
            offset = data_offset(stream, entry)
            if stored and not entry.is_dir():
                check(offset % 4 == 0, f"Unaligned ZIP entry {name}")
            if name == "resources.arsc":
                check(stored, "Compressed resources.arsc")
            if name.endswith(".dex"):
                check(re.fullmatch(r"classes(?:[2-9]|[1-9]\d+)?\.dex", name), f"Unexpected DEX {name}")
                dex[name] = audit_dex(data, classes, applications)
            if name.endswith(".so"):
                prefix, abi, library = name.split("/")
                check(prefix == "lib", "Native library outside lib/")
                if stored:
                    check(offset % PAGE == 0, f"Library offset not aligned to 16 KiB: {name}")
                native.setdefault(abi, {})[library] = {
                    "stored": stored, "zipOffset": offset, "segmentAlignments": audit_elf(data, abi)}
        check(all(f"classes{i}.dex" in dex for i in range(2, len(dex) + 1)), "Missing DEX file")
        check({"arm64-v8a", "armeabi-v7a"} <= native.keys(), "Both ARM ABIs are required")
        check(native["arm64-v8a"].keys() == native["armeabi-v7a"].keys(), "Different ARM libraries")
        for cls, methods in REQUIRED.items():
            check(cls in applications, f"Missing Alarmin class {cls}")
            missing = set(methods.split()) - applications[cls]
            check(not missing, f"Missing implementations in {cls}: {sorted(missing)}")
        stream.seek(0)
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    return {"result": "PASS", "file": path.name, "sha256": digest, "entries": len(entries),
            "dex": dex, "classes": len(classes), "alarminClasses": len(applications),
            "requiredClasses": len(REQUIRED), "native": native}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    try:
        print(json.dumps(audit(parser.parse_args().apk), indent=2))
    except (OSError, ValueError, IndexError, struct.error, zipfile.BadZipFile, zlib.error) as error:
        sys.exit(f"FAIL: {error}")
