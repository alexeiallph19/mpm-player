#!/usr/bin/env bash
set -euo pipefail

ABI="${1:?Usage: build-libmpv-android.sh <arm64-v8a|armeabi-v7a>}"
: "${ANDROID_NDK_HOME:?ANDROID_NDK_HOME must point to the Android NDK}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$ROOT/.native-build/$ABI"
PREFIX="$ROOT/out/$ABI"
HOST_TAG="linux-x86_64"
TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST_TAG"
API=30

case "$ABI" in
  arm64-v8a)
    TARGET=aarch64-linux-android
    FFMPEG_ARCH=aarch64
    CPU=armv8-a
    ;;
  armeabi-v7a)
    TARGET=armv7a-linux-androideabi
    FFMPEG_ARCH=arm
    CPU=armv7-a
    ;;
  *) echo "Unsupported ABI: $ABI"; exit 2 ;;
esac

CC="$TOOLCHAIN/bin/$TARGET$API-clang"
CXX="$TOOLCHAIN/bin/$TARGET$API-clang++"
AR="$TOOLCHAIN/bin/llvm-ar"
RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
STRIP="$TOOLCHAIN/bin/llvm-strip"

mkdir -p "$WORK" "$PREFIX"
cd "$WORK"

# Pinned upstream FFmpeg source. Static/PIC so libmpv can contain its codec libraries.
if [ ! -d ffmpeg ]; then
  git clone --depth 1 --branch n7.1.1 https://github.com/FFmpeg/FFmpeg.git ffmpeg
fi
cd ffmpeg
./configure \
  --prefix="$PREFIX" --target-os=android --arch="$FFMPEG_ARCH" --cpu="$CPU" \
  --enable-cross-compile --cc="$CC" --cxx="$CXX" --ar="$AR" --ranlib="$RANLIB" --strip="$STRIP" \
  --sysroot="$TOOLCHAIN/sysroot" --enable-pic --enable-static --disable-shared \
  --disable-programs --disable-doc --disable-debug --disable-autodetect \
  --enable-avcodec --enable-avformat --enable-avutil --enable-swresample --enable-swscale \
  --enable-network --enable-protocol=file,pipe,http,https,tcp,tls,crypto,data \
  --enable-demuxer=matroska,mov,avi,mpegts,mpegps,flv,ogg,wav,mp3,flac,aac,ape \
  --enable-decoder=h264,hevc,vp8,vp9,av1,mpeg4,mpeg2video,mpeg1video,vc1,wmv3,vorbis,opus,aac,ac3,eac3,dts,flac,mp3,alac,pcm_s16le,subrip,ass \
  --enable-parser=h264,hevc,vp9,av1,aac,ac3,dts,mpegaudio,mpegvideo,opus,vorbis \
  --enable-hwaccels --enable-jni --enable-mediacodec --enable-zlib
make -j"$(nproc)"
make install
cd "$WORK"

if [ ! -d mpv ]; then
  git clone --depth 1 --branch v0.40.0 https://github.com/mpv-player/mpv.git mpv
fi
cd mpv
cat > android-cross.ini <<EOF
[binaries]
c = '$CC'
cpp = '$CXX'
ar = '$AR'
strip = '$STRIP'
'pkg-config' = 'pkg-config'

[host_machine]
system = 'android'
cpu_family = '$([ "$ABI" = arm64-v8a ] && echo aarch64 || echo arm)'
cpu = '$CPU'
endian = 'little'

[properties]
needs_exe_wrapper = true
sys_root = '$TOOLCHAIN/sysroot'

[built-in options]
c_args = ['-fPIC']
cpp_args = ['-fPIC']
c_link_args = ['-Wl,-z,max-page-size=16384']
cpp_link_args = ['-Wl,-z,max-page-size=16384']
EOF
export PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"
export PKG_CONFIG_SYSROOT_DIR="$TOOLCHAIN/sysroot"
meson setup build-android --cross-file android-cross.ini --prefix="$PREFIX" \
  --default-library=shared -Dlibmpv=true -Dbuild-date=false -Dtests=false \
  -Dlua=disabled -Djavascript=disabled -Dlibass=disabled -Duchardet=disabled \
  -Dlibarchive=disabled -Ddrm=disabled -Dwayland=disabled -Dx11=disabled \
  -Degl-android=enabled -Dandroid-media-ndk=enabled -Dgl=enabled -Dvulkan=disabled
ninja -C build-android
ninja -C build-android install
mkdir -p "$PREFIX/include/mpv"
cp "$ROOT/.native-build/$ABI/mpv/include/mpv/"*.h "$PREFIX/include/mpv/"
echo "Built libmpv for $ABI in $PREFIX"
