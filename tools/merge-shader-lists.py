#!/usr/bin/env python3
# Porpoise - merges players' shader lists (Dolphin .uidcache, version 9) into
# shader-lists/v9 and rewrites its index.txt (shader-lists/README.md).
# SPDX-License-Identifier: GPL-3.0-or-later
import os
import re
import struct
import sys

MAGIC, VERSION, RECORD = 0x44495550, 9, 566
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "shader-lists", "v9")


def records(data):
    if len(data) < 8 or (len(data) - 8) % RECORD:
        return None
    magic, version = struct.unpack_from("<II", data)
    if magic != MAGIC or version != VERSION:
        return None
    return [data[i:i + RECORD] for i in range(8, len(data), RECORD)]


def main(folders):
    os.makedirs(OUT, exist_ok=True)
    for folder in folders:
        for name in sorted(os.listdir(folder)):
            m = re.fullmatch(r"([A-Z0-9]{6})\.uidcache", name)
            if not m:
                continue
            with open(os.path.join(folder, name), "rb") as f:
                new = records(f.read())
            if new is None:
                print(f"skipped {name}: not a version {VERSION} list")
                continue
            path = os.path.join(OUT, name)
            have = []
            if os.path.exists(path):
                with open(path, "rb") as f:
                    have = records(f.read()) or []
            seen = set(have)
            added = [r for r in new if r not in seen and not seen.add(r)]
            with open(path, "wb") as f:
                f.write(struct.pack("<II", MAGIC, VERSION) + b"".join(have + added))
            print(f"{m.group(1)}: {len(added)} added, {len(have) + len(added)} in all")
    lines = ["# Porpoise's shared shader lists (Dolphin's per-game .uidcache, version 9).",
             "# One line a game: <game ID> <size in bytes>. Written by tools/merge-shader-lists.py."]
    for name in sorted(os.listdir(OUT)):
        if name.endswith(".uidcache"):
            lines.append(f"{name[:6]} {os.path.getsize(os.path.join(OUT, name))}")
    with open(os.path.join(OUT, "index.txt"), "w") as f:
        f.write("\n".join(lines) + "\n")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit("usage: merge-shader-lists.py <folder> [<folder>...]")
    main(sys.argv[1:])
