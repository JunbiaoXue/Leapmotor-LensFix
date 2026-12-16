#!/bin/zsh
set -eu
embedded="${1:-}"
if [[ -n "$embedded" ]]; then embedded="${embedded:A}"; fi
cd "$(dirname "$0")/../src"
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
export MACOSX_DEPLOYMENT_TARGET=14.0
clang -O3 -fblocks -c Lens.c -o "$temp/Lens.o"
common=(-swift-version 5 -O -module-cache-path "${SWIFT_MODULE_CACHE_PATH:-$temp/cache}" -import-objc-header Lens.h Engine.swift "$temp/Lens.o")
swiftc "${common[@]}" Model.swift Smoke.swift -o "$temp/test"
swiftc "${common[@]}" cli.swift -o "$temp/cli"
# No recordings are required. Use a moving test pattern with a short audio track.
ffmpeg -v error -f lavfi -i 'testsrc2=size=1920x1536:rate=25:duration=2' \
    -f lavfi -i 'sine=duration=2' -c:v libx264 -preset ultrafast -g 25 -bf 0 -c:a aac "$temp/input.mp4"
ffmpeg -v error -i "$temp/input.mp4" -c:v copy -an -bsf:v h264_mp4toannexb "$temp/raw.h264"
if [[ -n "$embedded" ]]; then
    mkdir -p "$temp/Contents/Helpers"
    cp "$embedded"/{ffmpeg,ffprobe} "$temp/Contents/Helpers"
    "$temp/test" "$temp/input.mp4" "$temp" "$temp/Contents/Helpers"
else
    "$temp/test" "$temp/input.mp4" "$temp"
fi
"$temp/cli" "$temp/raw.h264" "$temp" 0
check_video() {
    local stream=$(ffprobe -v error -select_streams v:0 -show_entries stream=width,height,avg_frame_rate,nb_frames -of csv=p=0 "$1")
    [[ "$stream" == "$2,25/1,50" ]] || { echo "Unexpected video stream: $stream"; exit 1; }
}
check_video "$temp/raw_前视.mp4" "960,540"
check_video "$temp/input_四路_2.mp4" "1920,1080"
[[ $(ffprobe -v error -select_streams a:0 -show_entries stream=codec_name -of csv=p=0 "$temp/input_四路.mp4") == aac ]]
[[ $(find "$temp" -name '.LensFix-*.mp4' | wc -l) -eq 0 ]]
echo "All tests passed."
