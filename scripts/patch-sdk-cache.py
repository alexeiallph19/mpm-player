#!/usr/bin/env python3
"""Patch the pinned upstream installer to reuse cached Android SDK files."""
from pathlib import Path
import sys

root = Path(sys.argv[1])
script = root / "buildscripts/include/download-sdk.sh"
source = script.read_text(encoding="utf-8")

old_sdk = '\t"$exe" --sdk_root="\${ANDROID_HOME}" "$@"'
new_sdk = '''\tif [ -d "./android-sdk-$os/platforms/android-\${v_sdk_platform}" ] && [ -d "./android-sdk-$os/build-tools/\${v_sdk_build_tools}" ] && [ -d "./android-sdk-$os/extras/android/m2repository" ]; then
\t\techo "Android SDK packages already cached; skipping sdkmanager."
\telse
\t\t"$exe" --sdk_root="\${ANDROID_HOME}" "$@"
\tfi'''
if old_sdk in source:
    source = source.replace(old_sdk, new_sdk, 1)
elif 'Android SDK packages already cached; skipping sdkmanager.' not in source:
    raise SystemExit("Could not safely locate sdkmanager call in pinned upstream script.")

old_gas = '''$WGET "https://github.com/FFmpeg/gas-preprocessor/raw/master/gas-preprocessor.pl" \\
\t-O bin/gas-preprocessor.pl
chmod +x bin/gas-preprocessor.pl'''
new_gas = '''if [ ! -s bin/gas-preprocessor.pl ]; then
\t$WGET "https://github.com/FFmpeg/gas-preprocessor/raw/master/gas-preprocessor.pl" \\
\t\t-O bin/gas-preprocessor.pl
else
\techo "gas-preprocessor already cached; skipping download."
fi
chmod +x bin/gas-preprocessor.pl'''
if old_gas in source:
    source = source.replace(old_gas, new_gas, 1)
elif 'gas-preprocessor already cached; skipping download.' not in source:
    raise SystemExit("Could not safely locate gas-preprocessor download in pinned upstream script.")

script.write_text(source, encoding="utf-8")
print("Cached SDK package and gas-preprocessor checks are ready.")
