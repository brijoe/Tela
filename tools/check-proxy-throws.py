#!/usr/bin/env python3
"""Check real APK metadata used by Java Proxy's checked-exception dispatch."""
import argparse
import json
from pathlib import Path
import re
import struct
import zipfile

TARGETS = {
    "Ldadb/Dadb;": {"open"},
    "Lapp/tela/core/adb/AdbSocketClient$IdleReadable;": {"allowIdleReads", "setReadTimeout"},
}


def uleb(data, offset):
    value = 0
    for shift in range(0, 35, 7):
        byte = data[offset]
        offset += 1
        value |= (byte & 127) << shift
        if not byte & 128:
            return value, offset
    raise ValueError("Invalid ULEB128")


def dex_contract(data):
    assert data[:4] == b"dex\n"
    string_count, string_offset, type_count, type_offset = struct.unpack_from("<4I", data, 56)
    _, method_offset, class_count, class_offset = struct.unpack_from("<4I", data, 88)
    strings = []
    for index in range(string_count):
        offset = struct.unpack_from("<I", data, string_offset + index * 4)[0]
        _, offset = uleb(data, offset)
        strings.append(data[offset:data.index(0, offset)].decode("utf-8", errors="replace"))
    types = [strings[struct.unpack_from("<I", data, type_offset + index * 4)[0]] for index in range(type_count)]
    result = {}
    for index in range(class_count):
        fields = struct.unpack_from("<8I", data, class_offset + index * 32)
        descriptor, annotations_offset = types[fields[0]], fields[5]
        if descriptor not in TARGETS:
            continue
        methods = {name: [] for name in TARGETS[descriptor]}
        result[descriptor] = methods
        if not annotations_offset:
            continue
        _, field_count, method_count, _ = struct.unpack_from("<4I", data, annotations_offset)
        offset = annotations_offset + 16 + field_count * 8
        for method_index in range(method_count):
            method_id, annotation_set = struct.unpack_from("<II", data, offset + method_index * 8)
            _, _, name_index = struct.unpack_from("<HHI", data, method_offset + method_id * 8)
            name = strings[name_index]
            if name not in methods:
                continue
            annotation_count = struct.unpack_from("<I", data, annotation_set)[0]
            for annotation_index in range(annotation_count):
                item = struct.unpack_from("<I", data, annotation_set + 4 + annotation_index * 4)[0]
                annotation_type, cursor = uleb(data, item + 1)
                if types[annotation_type] != "Ldalvik/annotation/Throws;":
                    continue
                element_count, cursor = uleb(data, cursor)
                assert element_count == 1
                element_name, cursor = uleb(data, cursor)
                assert strings[element_name] == "value"
                assert data[cursor] == 0x1C, "Throws must contain an encoded array"
                count, cursor = uleb(data, cursor + 1)
                exceptions = []
                for _ in range(count):
                    header = data[cursor]
                    cursor += 1
                    assert header & 31 == 0x18, "Throws array must contain types"
                    width = (header >> 5) + 1
                    type_index = int.from_bytes(data[cursor:cursor + width], "little")
                    cursor += width
                    exceptions.append(types[type_index])
                methods[name] = sorted(exceptions)
    return result


def apk_contract(path):
    result = {}
    with zipfile.ZipFile(path) as archive:
        for name in archive.namelist():
            if re.fullmatch(r"classes\d*\.dex", name):
                result.update(dex_contract(archive.read(name)))
    assert set(result) == set(TARGETS), "Missing proxy interface definitions"
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("baseline", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("--mapping", type=Path, help="R8 mapping for the candidate")
    parser.add_argument("--assert-preserved", action="store_true")
    args = parser.parse_args()
    baseline, candidate = apk_contract(args.baseline), apk_contract(args.candidate)
    if args.mapping:
        inverse = {}
        with args.mapping.open(encoding="utf-8") as mapping:
            for line in mapping:
                match = re.fullmatch(r"(\S+) -> (\S+):\n?", line)
                if match:
                    original, renamed = match.groups()
                    inverse["L" + renamed.replace(".", "/") + ";"] = "L" + original.replace(".", "/") + ";"
        candidate = {cls: {method: sorted(inverse.get(exc, exc) for exc in exceptions) for method, exceptions in methods.items()} for cls, methods in candidate.items()}
    preserved = baseline == candidate and all(exceptions for methods in baseline.values() for exceptions in methods.values())
    print(json.dumps({"baseline": baseline, "candidate": candidate, "throws_contract_preserved": bool(preserved)}, indent=2))
    if args.assert_preserved and not preserved:
        raise SystemExit("Proxy checked-exception declarations were removed or changed")


if __name__ == "__main__":
    main()
