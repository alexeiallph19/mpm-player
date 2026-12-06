#!/usr/bin/env bash
# Reproducible native libmpv build for MPM Player.
# Upstream source is pinned in .mpv-android at 1d3d90ab7c4f5f2e8939f90855b0ba56722851e3.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MPV_DIR="${MPV_ANDROID_DIR:-$ROOT_DIR/.mpv-android}"
if [[ "$MPV_DIR" != /* ]]; then MPV_DIR="$ROOT_DIR/$MPV_DIR"; fi
MPV_DIR="$(cd "$MPV_DIR" && pwd)"
JOBS="${BUILD_JOBS:-$(nproc)}"

if [[ ! -f "$MPV_DIR/buildscripts/buildall.sh" ]]; then
  echo "ERROR: mpv-android source not found at $MPV_DIR" >&2
  exit 1
fi

EXPECTED_REV="1d3d90ab7c4f5f2e8939f90855b0ba56722851e3"
ACTUAL_REV="$(git -C "$MPV_DIR" rev-parse HEAD)"
if [[ "$ACTUAL_REV" != "$EXPECTED_REV" ]]; then
  echo "ERROR: mpv-android revision mismatch: expected $EXPECTED_REV, got $ACTUAL_REV" >&2
  exit 1
fi

cd "$MPV_DIR/buildscripts"

# Keep upstream FFmpeg flags unchanged. Mbed TLS 3 requires --enable-version3,
# so this native bundle is distributed under GPL-3.0-or-later. The project source
# is GPL-2.0-or-later, which permits this later-version distribution.
if ! grep -q -- '--enable-{gpl,version3}' scripts/ffmpeg.sh; then
  echo "ERROR: FFmpeg upstream flags changed; re-audit native licensing before building." >&2
  exit 1
fi
./download.sh

# Package the actual license texts from every downloaded native dependency.
LICENSE_SOURCE="$MPV_DIR/buildscripts/deps"
LICENSE_DEST="$ROOT_DIR/app/src/main/assets/licenses/native"
rm -rf "$LICENSE_DEST"
mkdir -p "$LICENSE_DEST"
if [[ ! -d "$LICENSE_SOURCE" ]]; then
  echo "ERROR: native dependency sources were not downloaded." >&2
  exit 1
fi
find "$LICENSE_SOURCE" -type f \( -iname 'COPYING*' -o -iname 'LICENSE*' -o -iname 'COPYRIGHT*' -o -iname 'FTL.TXT' \) -print0 |
while IFS= read -r -d '' FILE; do
  RELATIVE="${FILE#"$LICENSE_SOURCE"/}"
  SAFE_NAME="$(printf '%s' "$RELATIVE" | sed 's#[/ ]#__#g')"
  cp "$FILE" "$LICENSE_DEST/$SAFE_NAME"
done
if [[ -z "$(find "$LICENSE_DEST" -type f -print -quit)" ]]; then
  echo "ERROR: no native dependency license texts were found." >&2
  exit 1
fi

# Reuse cached native prefixes when available; otherwise build from the pinned sources.
if [[ ! -f prefix/armv7l/usr/local/lib/libmpv.so ]]; then
  ./buildall.sh --arch armv7l mpv
fi
if [[ ! -f prefix/arm64/usr/local/lib/libmpv.so ]]; then
  ./buildall.sh --arch arm64 mpv
fi
if [[ ! -f prefix/x86/usr/local/lib/libmpv.so ]]; then
  ./buildall.sh --arch x86 mpv
fi
if [[ ! -f prefix/x86_64/usr/local/lib/libmpv.so ]]; then
  ./buildall.sh --arch x86_64 mpv
fi

cd "$MPV_DIR"
NDK="$MPV_DIR/buildscripts/sdk/android-ndk-r30/ndk-build"
if [[ ! -x "$NDK" ]]; then
  echo "ERROR: Android NDK r30 ndk-build not found at $NDK" >&2
  exit 1
fi

PREFIX32="$MPV_DIR/buildscripts/prefix/armv7l/usr/local" \
PREFIX64="$MPV_DIR/buildscripts/prefix/arm64/usr/local" \
PREFIX_X86="$MPV_DIR/buildscripts/prefix/x86/usr/local" \
PREFIX_X64="$MPV_DIR/buildscripts/prefix/x86_64/usr/local" \
"$NDK" -C app/src/main -j"$JOBS"

for ABI in armeabi-v7a arm64-v8a x86 x86_64; do
  SOURCE="$MPV_DIR/app/src/main/libs/$ABI"
  DEST="$ROOT_DIR/app/src/main/jniLibs/$ABI"
  if [[ ! -d "$SOURCE" || ! -f "$SOURCE/libplayer.so" || ! -f "$SOURCE/libmpv.so" ]]; then
    echo "ERROR: incomplete native output for $ABI at $SOURCE" >&2
    exit 1
  fi
  mkdir -p "$DEST"
  cp -a "$SOURCE/." "$DEST/"
done

echo "libmpv native libraries are ready for armeabi-v7a, arm64-v8a, x86 and x86_64."
