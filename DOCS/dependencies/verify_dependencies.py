"""Verify the bundled Alarmin 1.0.0 inventory. Python 3.10+ and local inputs only."""
import argparse
from collections import Counter
import hashlib
import io
import json
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET
import zipfile


def require(ok, message):
    if not ok:
        raise ValueError(message)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def integers(data):
    value = shift = 0
    for byte in data:
        value |= (byte & 127) << shift
        if byte < 128:
            yield value
            value = shift = 0
        else:
            shift += 7
            require(shift < 70, "Invalid varint")
    require(not shift, "Truncated varint")


def fields(data):
    """Only the protobuf wire types in the AGP 9.4.1 release report."""
    pos = 0

    def varint():
        nonlocal pos
        start = pos
        while pos < len(data):
            pos += 1
            if data[pos - 1] < 128:
                return next(integers(data[start:pos]))
        raise ValueError("Truncated field")

    while pos < len(data):
        tag = varint()
        kind = tag & 7
        if kind == 0:
            value = varint()
        elif kind == 2:
            size = varint()
            require(pos + size <= len(data), "Truncated field payload")
            value = data[pos:pos + size]
            pos += size
        else:
            raise ValueError("Unknown protobuf field type")
        yield tag >> 3, value


def read_graph(data):
    raw = list(fields(data))
    repos = [dict(fields(dict(fields(v))[1]))[1].decode() for n, v in raw if n == 4]
    base, = (dict(fields(v)) for n, v in raw if n == 3)
    require(base[1] == b"base", "Unknown app module")
    direct = set(integers(base[2]))
    edges = {}
    for n, v in raw:
        if n == 2:
            edge = dict(fields(v))
            edges[edge.get(1, 0)] = sorted(set(integers(edge[2])))
    graph = []
    for n, v in raw:
        if n != 1:
            continue
        row = dict(fields(v))
        coords = origin = None
        if 1 in row:
            mvn = dict(fields(row[1]))
            coords = ":".join(mvn[k].decode() for k in (1, 2, 5))
            origin = repos[dict(fields(row[3])).get(1, 0)]
        binary = dict(fields(row[2]))[1].hex() if 2 in row else None
        idx = len(graph)
        graph.append(dict(index=idx, base_reference=idx in direct,
                          references=edges.get(idx, []), maven_coordinate=coords,
                          repository=origin, binary_sha256=binary))
    return graph


def url_stem(repo, coord):
    group, name, version = coord.split(":")
    return f"{repo}{group.replace('.', '/')}/{name}/{version}/{name}-{version}"


def paths(caches, coord, suffix):
    for cache in caches:
        directory = cache.joinpath(*coord.split(":"))
        yield from sorted(directory.glob("*/*." + suffix))


def cached(caches, coord, kind, expected):
    for path in paths(caches, coord, kind):
        data = path.read_bytes()
        if digest(data) == expected:
            return data
    raise ValueError(f"{coord}: missing or mismatched {kind}")


def pom_details(data):
    doc = ET.fromstring(data)
    parent = doc.find("./{*}parent")
    inherited = None
    if parent is not None:
        inherited = ":".join(parent.findtext("{*}" + key) or ""
                             for key in ("groupId", "artifactId", "version"))
    names = [e.text for e in doc.findall("./{*}licenses/{*}license/{*}name")]
    return names, inherited


def inspect_artifact(data, extension):
    counts = Counter()

    def scan(payload, runtime, root=False):
        with zipfile.ZipFile(io.BytesIO(payload)) as z:
            for name in z.namelist():
                if name.lower().endswith(".jar"):
                    scan(z.read(name), root and (name == "classes.jar" or name.startswith("libs/")))
                elif re.search(r"(?:^|/)(?:notice|license|copying)(?:[.].*)?$", name, re.I):
                    body = b" ".join(z.read(name).split())
                    require(body.startswith(b"Apache License Version 2.0"), "Review notice " + name)
                    counts["apache"] += 1
                elif runtime and name.endswith(".class"):
                    counts["classes"] += 1

    scan(data, extension == "jar", True)
    return dict(apache_license_files=counts["apache"], class_files=counts["classes"])


def inspect_native(data, aar=None):
    rows = []
    with zipfile.ZipFile(io.BytesIO(data)) as apk:
        for path in sorted(p for p in apk.namelist() if p.endswith(".so")):
            name = path.replace("lib/", "jni/", 1)
            raw = apk.read(path)
            if aar is not None:
                with zipfile.ZipFile(io.BytesIO(aar)) as z:
                    require(z.read(name) == raw, "APK/AAR native mismatch " + path)
            rows.append(dict(apk_path=path, aar_path=name, sha256=digest(raw)))
    return rows


def module_check(raw, filename, sha):
    variants = json.loads(raw)["variants"]
    return any(f.get("url") == filename and f.get("sha256") == sha
               for v in variants for f in v.get("files", []))


def verify_cache(caches, rows, native):
    aar = None
    for row in rows:
        coord = row["coordinate"]
        pom = cached(caches, coord, "pom", row["pom"]["sha256"])
        licenses, parent = pom_details(pom)
        license_coord = coord
        if not licenses:
            require(parent == row["license"]["declared_by"], "POM parent mismatch " + coord)
            inherited = cached(caches, parent, "pom", row["license"]["pom_sha256"])
            licenses, _ = pom_details(inherited)
            license_coord = parent
        require(licenses == [row["license"]["name"]] and license_coord == row["license"]["declared_by"],
                "License mismatch " + coord)
        bin_info = row["binary"]
        if bin_info:
            art = cached(caches, coord, bin_info["type"], bin_info["sha256"])
            require(inspect_artifact(art, bin_info["type"]) == bin_info["contents"],
                    "Changed artifact contents " + coord)
            if coord == native["coordinate"]:
                aar = art
        src = row["source"]
        if src.get("module_sha256"):
            module = cached(caches, coord, "module", src["module_sha256"])
            require(module_check(module, src["url"].split("/")[-1], src["sha256"]),
                    "Source checksum mismatch in module " + coord)
    require(aar is not None, "Missing native provider")
    return aar


def verify_sources(directory, rows):
    for row in rows:
        src = row["source"]
        path = directory / src["url"].split("/")[-1]
        data = path.read_bytes()
        require(digest(data) == src["sha256"], "Source mismatch " + str(path))
        if src["kind"] == "bom-pom":
            continue
        with zipfile.ZipFile(io.BytesIO(data)) as z:
            require(z.testzip() is None, "Source archive CRC failure " + str(path))
            kinds = Counter(Path(n).suffix.lower() for n in z.namelist()
                            if n.lower().endswith((".kt", ".java", ".c", ".h", ".cc", ".cpp", ".hpp")))
            require(dict(kinds) == src["source_files"], "Source count mismatch " + str(path))

def verify_inventory(rows):
    require(len(rows) == len(set(r["coordinate"] for r in rows)) == 102, "Wrong coordinate count")
    kinds = Counter()
    for i, row in enumerate(rows):
        agp = row["agp"]
        coord = row["coordinate"]
        require(i == agp["index"] and all(0 <= j < len(rows) for j in agp["references"]),
                "Bad graph index " + coord)
        require(agp["maven_coordinate"] in (None, coord), "Maven coordinate mismatch " + coord)
        require(agp["repository"] in (None, row["repository"]), "Origin mismatch " + coord)
        stem = url_stem(row["repository"], coord)
        binary = row["binary"]
        require(row["pom"]["url"] == stem + ".pom", "POM URL mismatch " + coord)
        require(agp["binary_sha256"] == (binary["sha256"] if binary else None),
                "Report checksum mismatch " + coord)
        if binary:
            require(binary["url"] == stem + "." + binary["type"], "Binary URL mismatch " + coord)
            kinds[binary["type"]] += 1
        src = row["source"]
        suffix = ".pom" if src["kind"] == "bom-pom" else "-sources.jar"
        require(src["url"] == stem + suffix, "Source URL mismatch " + coord)
        kinds[src["kind"]] += 1
    require(kinds == Counter({"jar": 14, "aar": 52, "source-jar": 91, "empty-jar": 8, "bom-pom": 3}),
            "Unexpected inventory totals")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--report", type=Path, help="Original AGP release dependencies.pb")
    parser.add_argument("--apk", type=Path, help="Original signed release APK")
    parser.add_argument("--cache", type=Path, action="append", help="Gradle files-2.1 directory, repeatable")
    parser.add_argument("--sources", type=Path, help="Flat directory of 99 source JARs and 3 BOM POMs")
    parser.add_argument("--cpp", type=Path, help="Graphics Path release src/main/cpp directory")
    args = parser.parse_args()
    inventory = json.loads(Path(__file__).with_name("dependencies.json").read_text(encoding="utf-8-sig"))
    rows = inventory["dependencies"]
    native = inventory["native"]
    verify_inventory(rows)
    print("Inventory consistent: 102 coordinates, 52 AAR, 14 JAR, 36 entries without a binary digest.")
    if args.report:
        report = args.report.read_bytes()
        require(digest(report) == inventory["report_sha256"], "Original report hash mismatch")
        require(read_graph(report) == [r["agp"] for r in rows], "Report graph mismatch")
        print("Verified original AGP report and graph.")
    aar = None
    if args.cache:
        aar = verify_cache(args.cache, rows, native)
        print("Verified 102 POMs, inherited license, 66 binaries and 93 module source hashes.")
    if args.apk:
        apk = args.apk.read_bytes()
        require(digest(apk) == inventory["apk_sha256"], "Original APK hash mismatch")
        require(inspect_native(apk, aar) == native["binaries"], "Native library mismatch")
        print("Verified original APK and native digests." if aar is None
              else "Verified original APK and identical native libraries in APK and AAR.")
    if args.sources:
        verify_sources(args.sources, rows)
        print("Verified 99 source archives and three BOM descriptors.")
    if args.cpp:
        for record in native["sources"]:
            data = (args.cpp / record["name"]).read_bytes()
            require(digest(data) == record["sha256"], "Native source changed " + record["name"])
        print("Verified release native source files, including build definition and export map.")
    if not any(vars(args).values()):
        print("No external inputs checked. See --help for independent checks.")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, KeyError, OSError, zipfile.BadZipFile) as exc:
        sys.exit("Verification failed: " + str(exc))

