#!/usr/bin/env python3
"""Copy the pinned engine's ARM shared libraries into the standalone MPM app."""
from pathlib import Path
import shutil
import sys

if len(sys.argv) != 3:
    raise SystemExit("usage: package-native-libs.py UPSTREAM_APP_DIR MPM_APP_DIR")

upstream = Path(sys.argv[1]).resolve()
destination = Path(sys.argv[2]).resolve()
required = {"libmpv.so", "libplayer.so"}
found = {}

for candidate in upstream.rglob("libmpv.so"):
    folder = candidate.parent
    if not required.issubset({p.name for p in folder.glob("*.so")}):
        continue
    abi = folder.name
    if abi not in {"armeabi-v7a", "arm64-v8a"}:
        continue
    found[abi] = folder

missing = {"armeabi-v7a", "arm64-v8a"} - set(found)
if missing:
    raise SystemExit(
        "Could not find complete libmpv native libraries for: "
        + ", ".join(sorted(missing))
        + f". Searched under {upstream}"
    )

for abi, source in found.items():
    target = destination / "app/src/main/jniLibs" / abi
    target.mkdir(parents=True, exist_ok=True)
    for library in source.glob("*.so"):
        shutil.copy2(library, target / library.name)
    names = {p.name for p in target.glob("*.so")}
    if not required.issubset(names):
        raise SystemExit(f"Incomplete native library set for {abi}")
    print(f"Packaged {len(names)} native libraries for {abi}")

print("Standalone MPM native libraries are ready.")
