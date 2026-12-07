#!/usr/bin/env python3
"""Apply the MPM package identity and license assets to the pinned mpv-android tree."""
from pathlib import Path
import re
import shutil
import sys

if len(sys.argv) != 2:
    raise SystemExit("usage: prepare-mpm.py PATH_TO_MPV_ANDROID")

root = Path(sys.argv[1]).resolve()
gradle = root / "app/build.gradle"
manifest = root / "app/src/main/AndroidManifest.xml"
strings = root / "app/src/main/res/values/strings.xml"

for path in (gradle, manifest, strings):
    if not path.is_file():
        raise SystemExit(f"Required upstream file is missing: {path}")

g = gradle.read_text(encoding="utf-8")
if "applicationId 'com.mpmplayer.android'" not in g:
    g, count = re.subn(r"(defaultConfig\s*\{)", r"\1\n        applicationId 'com.mpmplayer.android'\n        versionCode 24\n        versionName '0.1.0-MPM'", g, count=1)
    if count != 1:
        raise SystemExit("Could not safely patch the upstream defaultConfig block.")
g = g.replace('src/main/jniLibs/${abi}', 'src/main/libs/${abi}')
if "jniLibs.srcDirs = ['src/main/libs']" not in g:
    marker = "\n    splits {"
    if marker not in g:
        raise SystemExit("Could not find the upstream ABI splits block.")
    g = g.replace(marker, "\n    sourceSets { main { jniLibs.srcDirs = ['src/main/libs'] } }\n" + marker, 1)
g = re.sub(r"(?m)^\s*versionCode\s+\d+\s*$", "        versionCode 24", g)
g = re.sub(r'(?m)^\s*versionName\s+.*$', '        versionName "0.1.0-MPM"', g)
gradle.write_text(g, encoding="utf-8")

s = strings.read_text(encoding="utf-8")
s, count = re.subn(r'<string name="mpv_activity">.*?</string>',
                   '<string name="mpv_activity">MPM Player</string>', s, count=1, flags=re.S)
if count != 1:
    raise SystemExit("Could not safely set the application label.")
strings.write_text(s, encoding="utf-8")

m = manifest.read_text(encoding="utf-8")
m = m.replace('android:icon="@mipmap/mpv_launcher_icon"', 'android:icon="@drawable/ic_mpm_logo"')
m = m.replace('android:roundIcon="@mipmap/mpv_launcher_icon"', 'android:roundIcon="@drawable/ic_mpm_logo"')
manifest.write_text(m, encoding="utf-8")

icon = root / "app/src/main/res/drawable/ic_mpm_logo.xml"
icon.parent.mkdir(parents=True, exist_ok=True)
icon.write_text("""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#101010"
        android:pathData="M14,4h80a10,10 0,0 1,10 10v80a10,10 0,0 1,-10 10h-80a10,10 0,0 1,-10 -10v-80a10,10 0,0 1,10 -10z"/>
    <path android:strokeColor="#FFFFFF" android:strokeWidth="5"
        android:strokeLineCap="square" android:strokeLineJoin="miter"
        android:fillColor="#00000000"
        android:pathData="M12,70 L12,36 L25,51 L38,36 L38,70 M45,70 L45,36 L60,36 C76,36 76,56 60,56 L45,56 M73,70 L73,36 L86,51 L99,36 L99,70"/>
    <path android:fillColor="#4DA3FF"
        android:pathData="M47,78 L61,78 L54,88z"/>
</vector>
""", encoding="utf-8")

assets = root / "app/src/main/assets/licenses"
assets.mkdir(parents=True, exist_ok=True)
repo_root = Path(__file__).resolve().parents[1]
shutil.copy2(repo_root / "LICENSE", assets / "GPL-2.0.txt")
shutil.copy2(root / "LICENSE", assets / "mpv-android-MIT.txt")

# Preserve native dependency notices in the APK. Missing individual license
# files are tolerated because dependencies use different naming conventions.
deps = root / "buildscripts/deps"
native_licenses = assets / "native"
native_licenses.mkdir(parents=True, exist_ok=True)
if deps.is_dir():
    patterns = ("COPYING*", "LICENSE*", "COPYRIGHT*", "FTL.TXT")
    found = 0
    for pattern in patterns:
        for source in deps.rglob(pattern):
            if not source.is_file():
                continue
            rel = source.relative_to(deps)
            target_name = "__".join(rel.parts)
            shutil.copy2(source, native_licenses / target_name)
            found += 1
    if found == 0:
        print("WARNING: no dependency license files discovered; inspect upstream notices.")

print("Prepared MPM identity, ARM native-library packaging, icon, and license assets.")
, '        versionName "0.1.0-MPM"', g)
gradle.write_text(g, encoding="utf-8")

s = strings.read_text(encoding="utf-8")
s, count = re.subn(r'<string name="mpv_activity">.*?</string>',
                   '<string name="mpv_activity">MPM Player</string>', s, count=1, flags=re.S)
if count != 1:
    raise SystemExit("Could not safely set the application label.")
strings.write_text(s, encoding="utf-8")

m = manifest.read_text(encoding="utf-8")
m = m.replace('android:icon="@mipmap/mpv_launcher_icon"', 'android:icon="@drawable/ic_mpm_logo"')
m = m.replace('android:roundIcon="@mipmap/mpv_launcher_icon"', 'android:roundIcon="@drawable/ic_mpm_logo"')
manifest.write_text(m, encoding="utf-8")

icon = root / "app/src/main/res/drawable/ic_mpm_logo.xml"
icon.parent.mkdir(parents=True, exist_ok=True)
icon.write_text("""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#101010"
        android:pathData="M14,4h80a10,10 0,0 1,10 10v80a10,10 0,0 1,-10 10h-80a10,10 0,0 1,-10 -10v-80a10,10 0,0 1,10 -10z"/>
    <path android:strokeColor="#FFFFFF" android:strokeWidth="5"
        android:strokeLineCap="square" android:strokeLineJoin="miter"
        android:fillColor="#00000000"
        android:pathData="M12,70 L12,36 L25,51 L38,36 L38,70 M45,70 L45,36 L60,36 C76,36 76,56 60,56 L45,56 M73,70 L73,36 L86,51 L99,36 L99,70"/>
    <path android:fillColor="#4DA3FF"
        android:pathData="M47,78 L61,78 L54,88z"/>
</vector>
""", encoding="utf-8")

assets = root / "app/src/main/assets/licenses"
assets.mkdir(parents=True, exist_ok=True)
repo_root = Path(__file__).resolve().parents[1]
shutil.copy2(repo_root / "LICENSE", assets / "GPL-2.0.txt")
shutil.copy2(root / "LICENSE", assets / "mpv-android-MIT.txt")

# Preserve native dependency notices in the APK. Missing individual license
# files are tolerated because dependencies use different naming conventions.
deps = root / "buildscripts/deps"
native_licenses = assets / "native"
native_licenses.mkdir(parents=True, exist_ok=True)
if deps.is_dir():
    patterns = ("COPYING*", "LICENSE*", "COPYRIGHT*", "FTL.TXT")
    found = 0
    for pattern in patterns:
        for source in deps.rglob(pattern):
            if not source.is_file():
                continue
            rel = source.relative_to(deps)
            target_name = "__".join(rel.parts)
            shutil.copy2(source, native_licenses / target_name)
            found += 1
    if found == 0:
        print("WARNING: no dependency license files discovered; inspect upstream notices.")

print("Prepared MPM identity, ARM native-library packaging, icon, and license assets.")
