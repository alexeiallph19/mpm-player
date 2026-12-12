#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -ne 1 ]; then
  echo "Usage: build-libmpv-android.sh <arm64-v8a|armeabi-v7a>"
  exit 2
fi
ABI="$1"
if [ -z "$ANDROID_NDK_HOME" ]; then
  echo "ANDROID_NDK_HOME must point to the Android NDK"
  exit 2
fi

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$ROOT/.native-build/$ABI"
PREFIX="$ROOT/out/$ABI"
TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
API=30

case "$ABI" in
  arm64-v8a) TARGET=aarch64-linux-android; FFMPEG_ARCH=aarch64; CPU=armv8-a; CPU_FAMILY=aarch64 ;;
  armeabi-v7a) TARGET=armv7a-linux-androideabi; FFMPEG_ARCH=arm; CPU=armv7-a; CPU_FAMILY=arm ;;
  *) echo "Unsupported ABI: $ABI"; exit 2 ;;
esac

CC="$TOOLCHAIN/bin/$TARGET$API-clang"
CXX="$TOOLCHAIN/bin/$TARGET$API-clang++"
AR="$TOOLCHAIN/bin/llvm-ar"
RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
STRIP="$TOOLCHAIN/bin/llvm-strip"
SYSROOT="$TOOLCHAIN/sysroot"

mkdir -p "$WORK" "$PREFIX"
cd "$WORK"

cat > android-cross.ini <<EOF
[binaries]
c = '$CC'
cpp = '$CXX'
ar = '$AR'
strip = '$STRIP'
pkgconfig = 'pkg-config'

[host_machine]
system = 'android'
cpu_family = '$CPU_FAMILY'
cpu = '$CPU'
endian = 'little'

[properties]
needs_exe_wrapper = true

[built-in options]
c_args = ['-fPIC']
cpp_args = ['-fPIC']
# mpv is mostly C, but its shared library must carry the NDK unwinder
# dependency explicitly so Android can resolve __gxx_personality_v0.
c_link_args = ['-Wl,-z,max-page-size=16384', '-Wl,--no-as-needed', '-lc++_shared', '-lunwind', '-Wl,--no-undefined']
cpp_link_args = ['-Wl,-z,max-page-size=16384', '-Wl,--no-as-needed', '-lc++_shared', '-lunwind', '-Wl,--no-undefined']
EOF

export PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig:$PREFIX/share/pkgconfig"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig:$PREFIX/share/pkgconfig"
export PKG_CONFIG_ALLOW_CROSS=1
export PKG_CONFIG_ALL_STATIC=1


clone_tag() {
  local url="$1" tag="$2" dir="$3"
  if [ ! -d "$dir/.git" ]; then
    git clone --depth 1 --branch "$tag" "$url" "$dir"
  fi
}

meson_build() {
  local src="$1"
  shift
  local library_type=static
  if [ "$#" -gt 0 ] && [ "$1" = "--shared" ]; then
    library_type=shared
    shift
  fi
  local builddir="$src/build-android"
  if [ ! -d "$builddir" ]; then
    meson setup "$builddir" "$src" \
      --cross-file "$WORK/android-cross.ini" \
      --prefix="$PREFIX" --libdir=lib \
      --default-library="$library_type" --buildtype=release \
      --wrap-mode=nofallback "$@"
  fi
  ninja -C "$builddir"
  ninja -C "$builddir" install
}


# Build OpenSSL for Android so FFmpeg/libavformat can open HTTPS URLs.
clone_tag https://github.com/openssl/openssl.git openssl-3.4.1 "$WORK/openssl"
cd "$WORK/openssl"
export ANDROID_NDK_ROOT="$ANDROID_NDK_HOME"
export PATH="$TOOLCHAIN/bin:$PATH"
OPENSSL_TARGET=android-arm64
if [ "$ABI" = "armeabi-v7a" ]; then OPENSSL_TARGET=android-arm; fi
./Configure "$OPENSSL_TARGET" -D__ANDROID_API__="$API" \
  --prefix="$PREFIX" --openssldir="$PREFIX/ssl" \
  no-shared no-tests no-apps no-docs
make -j"$(nproc)"
make install_sw
cd "$WORK"

export PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig:$PREFIX/share/pkgconfig"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig:$PREFIX/share/pkgconfig"
export PKG_CONFIG_ALLOW_CROSS=1
export PKG_CONFIG_ALL_STATIC=1

# FFmpeg 7.1.1 satisfies mpv 0.42.0's minimum requirement (6.1).
clone_tag https://github.com/FFmpeg/FFmpeg.git n7.1.1 "$WORK/ffmpeg"
cd "$WORK/ffmpeg"
./configure \
  --prefix="$PREFIX" --target-os=android --arch="$FFMPEG_ARCH" --cpu="$CPU" \
  --enable-cross-compile --cc="$CC" --cxx="$CXX" --ar="$AR" --ranlib="$RANLIB" --strip="$STRIP" \
  --sysroot="$SYSROOT" --enable-pic --enable-static --disable-shared \
  --disable-programs --disable-doc --disable-debug --disable-autodetect \
  --enable-avcodec --enable-avformat --enable-avutil --enable-avfilter \
  --enable-swresample --enable-swscale --enable-network --enable-openssl \
  --enable-jni --enable-mediacodec --enable-zlib
make -j"$(nproc)"
make install

# Subtitle shaping stack.
clone_tag https://github.com/freetype/freetype.git VER-2-13-3 "$WORK/freetype"
meson_build "$WORK/freetype" \
  -Dbrotli=disabled -Dbzip2=disabled -Dpng=disabled -Dzlib=disabled \
  -Dharfbuzz=disabled -Dtests=disabled

clone_tag https://github.com/fribidi/fribidi.git v1.0.16 "$WORK/fribidi"
meson_build "$WORK/fribidi" -Ddocs=false -Dtests=false -Dbin=false

clone_tag https://github.com/harfbuzz/harfbuzz.git 10.0.1 "$WORK/harfbuzz"
meson_build "$WORK/harfbuzz" \
  -Dtests=disabled -Ddocs=disabled -Dutilities=disabled \
  -Dglib=disabled -Dgobject=disabled -Dicu=disabled \
  -Dgraphite2=disabled -Dfreetype=disabled

clone_tag https://github.com/libass/libass.git 0.17.3 "$WORK/libass"
meson_build "$WORK/libass" \
  -Dfontconfig=disabled -Drequire-system-font-provider=false \
  -Dtest=false -Dprofile=false -Dasm=disabled

# mpv 0.42.0 requires libplacebo 7.387.0 or newer.
clone_tag https://github.com/haasn/libplacebo.git v7.387.0 "$WORK/libplacebo"
git -C "$WORK/libplacebo" submodule update --init --recursive
meson_build "$WORK/libplacebo" \
  -Dopengl=enabled -Dvulkan=disabled -Dgl-proc-addr=enabled \
  -Dglslang=disabled -Dshaderc=disabled -Dlcms=disabled \
  -Ddovi=disabled -Dlibdovi=disabled -Dxxhash=disabled \
  -Dunwind=disabled -Ddemos=false -Dtests=false -Dbench=false -Dfuzz=false

# Upstream libmpv 0.42.0, built as a shared Android library.
clone_tag https://github.com/mpv-player/mpv.git v0.42.0 "$WORK/mpv"
meson_build "$WORK/mpv" --shared \
  -Dlibmpv=true -Dcplayer=false -Dbuild-date=false -Dtests=false \
  -Dlua=disabled -Djavascript=disabled -Duchardet=disabled \
  -Dlibarchive=disabled -Ddrm=disabled -Dwayland=disabled \
  -Dx11=disabled -Dlibavdevice=disabled -Dopensles=enabled \
  -Degl-android=enabled -Dandroid-media-ndk=enabled \
  -Dgl=enabled -Dplain-gl=enabled -Dvulkan=disabled

test -f "$PREFIX/lib/libmpv.so"
mkdir -p "$PREFIX/include/mpv" "$PREFIX/include/libavcodec"
cp "$WORK/mpv/include/mpv/"*.h "$PREFIX/include/mpv/"
cp "$WORK/ffmpeg/libavcodec/jni.h" "$PREFIX/include/libavcodec/jni.h"
echo "Built upstream libmpv 0.42.0 and its native dependencies for $ABI in $PREFIX"
