#!/bin/bash
# Build a minimal pair of standalone FFmpeg tools from the release source archives.
set -euo pipefail
cd "${1:?Pass a directory with ffmpeg-9.0.1.tar.xz and x264.tar.gz}"
src=$PWD
export MACOSX_DEPLOYMENT_TARGET=14.0
export LC_ALL=C
echo 'cf38e0e28c7e5605942c4a77755349b0145804a397af37eb1fb4c77cb237f635  ffmpeg-9.0.1.tar.xz
cd71a7515b0e9a012e1ac9b1f8415bebcaf6fc97d4db32286642ac4c0fbe24f9  x264.tar.gz' | shasum -a 256 -c -
jobs=${JOBS:-8}
tmp=$(mktemp -d /tmp/lensfixmedia.XXXXXXXX)
trap 'rm -rf "$tmp"' EXIT
tar -xf x264.tar.gz -C "$tmp"
tar -xf ffmpeg-9.0.1.tar.xz -C "$tmp"
cd "$tmp/x264-b35605ace3ddf7c1a5d67a2eb553f034aef41d55"
./configure --prefix="$tmp/deps" --enable-static --disable-cli --disable-opencl --enable-pic --bit-depth=8
make -j"$jobs"
make install
# Provide only the local static x264 package. Never link libraries from Homebrew.
export X264_ROOT="$tmp/deps"
cat > "$tmp/pkg-config" <<'PKG'
#!/bin/sh
case "$*" in
  --version) echo 1.0; exit 0 ;;
  *x264*) ;;
  *) exit 1 ;;
esac
case "$*" in
  *--exists*) test -f "$X264_ROOT/lib/libx264.a" ;;
  *--cflags*) echo "-I$X264_ROOT/include" ;;
  *--libs*) echo "-L$X264_ROOT/lib -lx264 -lpthread -lm" ;;
  *--variable=includedir*) echo "$X264_ROOT/include" ;;
  *--modversion*) echo 0.165 ;;
  *) exit 1 ;;
esac
PKG
chmod +x "$tmp/pkg-config"
export PATH="$tmp:/usr/bin:/bin:/usr/sbin:/sbin"
cd "$tmp/ffmpeg-9.0.1"
./configure --disable-everything --disable-autodetect --disable-network --disable-doc \
  --disable-debug --disable-shared --enable-static --disable-ffplay --enable-ffmpeg --enable-ffprobe \
  --enable-gpl --enable-libx264 --enable-videotoolbox --enable-pthreads --enable-zlib \
  --enable-protocol=file,pipe --enable-indev=lavfi --enable-filter=color,format,scale,aresample,aformat,anull,null,trim,atrim,fps,transpose,hflip,vflip \
  --enable-demuxer=mov,h264,rawvideo --enable-muxer=mp4,rawvideo,null \
  --enable-parser=h264,hevc,aac,mpegaudio,mpeg4video,ac3 --enable-bsf=h264_mp4toannexb,extract_extradata,aac_adtstoasc \
  --enable-decoder=h264,hevc,mpeg4,rawvideo,wrapped_avframe,aac,ac3,eac3,mp3,mp3float,alac,pcm_s16le,pcm_s16be,pcm_s24le,pcm_s24be \
  --enable-encoder=aac,rawvideo,libx264,h264_videotoolbox,wrapped_avframe || { tail -60 ffbuild/config.log; exit 1; }
make -j"$jobs" ffmpeg ffprobe
for tool in ffmpeg ffprobe; do
    cp "$tool" "$src/$tool"
    codesign --force --sign - "$src/$tool"
    otool -L "$tool"
done
cp COPYING.GPLv2 "$src/FFmpeg-GPLv2.txt"
cp "$tmp"/x264-*/COPYING "$src/x264-COPYING.txt"
