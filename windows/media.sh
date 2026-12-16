#!/usr/bin/env bash
# Run on Ubuntu 24.04 with MinGW-w64 and NASM. Build from the same source
# archives as the macOS installer, keeping the release builds reproducible.
set -euo pipefail
root=$PWD
mkdir -p dist/media
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
curl --fail --location --retry 3 --silent --show-error \
  https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/download/v1.1.0/LensFix-1.1.0-Installer-Sources.tar.gz -o sources.tgz
echo '929997c02741907d5a3865d1f92043f97aa795f3e618a0cdb1abb5d657ad86b5  sources.tgz' | sha256sum -c -
tar xzf sources.tgz --strip-components=2 LensFix-1.1.0-Installer-Sources/media/
tar xf x264.tar.gz
tar xf ffmpeg-9.0.1.tar.xz
export LC_ALL=C
export PKG_CONFIG_LIBDIR="$tmp/deps/lib/pkgconfig"
jobs=$(nproc)
cd x264-*/
./configure --host=x86_64-w64-mingw32 --cross-prefix=x86_64-w64-mingw32- --prefix="$tmp/deps" \
  --enable-static --disable-cli --disable-opencl --bit-depth=8
make -j"$jobs"
make install
cp COPYING "$root/dist/media/x264-COPYING.txt"
cd "$tmp/ffmpeg-9.0.1"
./configure --enable-cross-compile --arch=x86_64 --target-os=mingw32 --cross-prefix=x86_64-w64-mingw32- \
  --pkg-config=pkg-config --pkg-config-flags=--static --extra-ldflags=-static --disable-everything \
  --disable-autodetect --disable-network --disable-doc --disable-debug --disable-shared --enable-static \
  --disable-ffplay --enable-ffmpeg --enable-ffprobe --enable-gpl --enable-libx264 --enable-mediafoundation --enable-d3d11va \
  --enable-w32threads --enable-protocol=file,pipe --enable-indev=lavfi \
  --enable-filter=color,testsrc2,sine,format,scale,aresample,aformat,anull,null,trim,atrim,fps,transpose,hflip,vflip \
  --enable-demuxer=mov,h264,rawvideo --enable-muxer=mp4,rawvideo,null,h264 \
  --enable-parser=h264,hevc,aac,mpegaudio,mpeg4video,ac3 --enable-bsf=h264_mp4toannexb,extract_extradata,aac_adtstoasc \
  --enable-decoder=h264,hevc,mpeg4,rawvideo,wrapped_avframe,aac,ac3,eac3,mp3,mp3float,alac,pcm_s16le,pcm_s16be,pcm_s24le,pcm_s24be \
  --enable-encoder=aac,rawvideo,libx264,h264_mf,wrapped_avframe || { tail -100 ffbuild/config.log; exit 1; }
make -j"$jobs" ffmpeg.exe ffprobe.exe
cp ffmpeg.exe ffprobe.exe COPYING.GPLv2 "$root/dist/media/"
for exe in ffmpeg.exe ffprobe.exe; do x86_64-w64-mingw32-objdump -p "$exe" | grep 'DLL Name'; done
