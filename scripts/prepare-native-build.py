#!/usr/bin/env python3
"""Prepare the pinned Android libmpv source tree for native-only packaging."""
from pathlib import Path
import sys

root = Path(sys.argv[1]).resolve()
settings = root / "settings.gradle"
if not settings.is_file():
    raise SystemExit(f"Missing upstream Gradle settings: {settings}")
text = settings.read_text(encoding="utf-8")
if "rootProject.name" not in text:
    settings.write_text("rootProject.name = 'mpv-native-build'\n" + text, encoding="utf-8")
print("Prepared pinned libmpv source tree for native build only.")
