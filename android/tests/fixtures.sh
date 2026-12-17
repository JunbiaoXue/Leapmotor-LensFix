#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p fixtures
ffmpeg -loglevel error -f lavfi -i "color=c=teal:size=1920x1536:rate=25:duration=1,drawgrid=width=128:height=96:thickness=4:color=white,drawbox=x=960:y=768:w=960:h=768:c=red@0.7:t=fill" -f lavfi -i sine=duration=1 -c:a aac -c:v libx264 -pix_fmt yuv420p -profile:v main -level:v 6.0 -g 12 -bf 0 -refs 1 -x264-params "slices=1:scenecut=0" -y fixtures/grid.mp4
ffmpeg -loglevel error -i fixtures/grid.mp4 -map 0:v:0 -c copy -bsf:v h264_mp4toannexb -f h264 -y fixtures/grid.h264
