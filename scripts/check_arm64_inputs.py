#!/usr/bin/env python3
"""Source-only check of resolved AAR ARM64 ELF inputs, not an APK/device verification."""
import argparse
import json
from pathlib import Path
import struct
import zipfile

ELF_LIMIT = 262144
PAGE_16K = 16384
MODULES = {":app", ":provider-companion"}


def alignments(raw):
    if len(raw) < 64 or raw[:7] != b"\x7fELF\x02\x01\x01":
        raise ValueError("not a little-endian ELF64")
    kind, machine = struct.unpack_from("<HH", raw, 16)
    if kind != 3 or machine != 183:
        raise ValueError("not a shared AArch64 library")
    start = struct.unpack_from("<Q", raw, 32)[0]
    size, count = struct.unpack_from("<HH", raw, 54)
    if start < 64 or size != 56 or not 1 <= count <= 256 or start + count * size > len(raw):
        raise ValueError("invalid ELF program-header bounds")
    loads = []
    for i in range(count):
        header = start + i * size
        typ, _, offset, addr, _, _, _, align = struct.unpack_from("<IIQQQQQQ", raw, header)
        if typ != 1:
            continue
        if align == 0 or align & (align - 1) or (addr - offset) % align != 0:
            raise ValueError("invalid ELF LOAD alignment")
        loads.append(align)
    if not loads:
        raise ValueError("no ELF LOAD segments")
    return loads


def audit(index):
    if set(index) != MODULES:
        raise ValueError("expected the main and companion SDK inputs")
    records = {}
    for module, rows in index.items():
        if not isinstance(rows, list) or len(rows) > 350:
            raise ValueError("invalid runtime AAR inventory")
        seen = set()
        for row in rows:
            with zipfile.ZipFile(row["path"]) as archive:
                entries = set(archive.namelist())
                all_libraries = {n.split("/")[-1] for n in entries if n.startswith("jni/") and n.endswith(".so")}
                arm = sorted(n for n in entries if n.startswith("jni/arm64-v8a/") and n.endswith(".so"))
                if all_libraries - {n.split("/")[-1] for n in arm}:
                    raise ValueError(f"missing ARM64 dependency library in {row['coordinate']}")
                for entry in arm:
                    name = entry.split("/")[-1]
                    if name in seen:
                        raise ValueError(f"duplicate ARM64 library: {name}")
                    seen.add(name)
                    with archive.open(entry) as library:
                        loads = alignments(library.read(ELF_LIMIT))
                    record = dict(dependency=row["coordinate"], library=name,
                                  elf="AArch64 ELF64", minimum_load_alignment=min(loads),
                                  aligned_for_16k=min(loads) >= PAGE_16K)
                    records.setdefault(module, []).append(record)
        records.setdefault(module, [])
    if not records[":app"]:
        raise ValueError("the main app native dependency inputs are missing")
    return {"checked_abi": "arm64-v8a", "modules": records}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("index", type=Path)
    parser.add_argument("report", type=Path)
    args = parser.parse_args()
    try:
        if args.index.stat().st_size > 4_194_304:
            raise ValueError("index too large")
        result = audit(json.loads(args.index.read_text(encoding="utf-8")))
    except (ValueError, OSError, KeyError, TypeError, zipfile.BadZipFile) as error:
        raise SystemExit(f"Unable to verify native AAR inputs: {error}")
    result["all_load_segments_support_16k"] = all(
        item["aligned_for_16k"] for group in result["modules"].values() for item in group
    )
    args.report.parent.mkdir(parents=True, exist_ok=True)
    args.report.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result, indent=2))
    if not result["all_load_segments_support_16k"]:
        raise SystemExit("At least one ARM64 dependency is not 16 KiB segment-aligned; do not release.")


if __name__ == "__main__":
    main()
