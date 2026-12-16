#!/bin/zsh
set -eu
cd "$(dirname "$0")"
dest="${OUTPUT_DIR:-$PWD}"
mkdir -p "$dest"
dest="${dest:A}"
app="$dest/零跑镜头矫正.app"
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
export MACOSX_DEPLOYMENT_TARGET=14.0
mkdir -p "$app/Contents/MacOS" "$app/Contents/Resources"
swift -module-cache-path "${SWIFT_MODULE_CACHE_PATH:-$temp/cache}" scripts/Icon.swift assets/LensFix.png "$app/Contents/Resources/LensFix.icns"
cp src/Info.plist "$app/Contents/"
cd src
clang -O3 -fblocks -c Lens.c -o "$temp/Lens.o"
swiftc -swift-version 5 -O -module-cache-path "${SWIFT_MODULE_CACHE_PATH:-$temp/cache}" \
    -import-objc-header Lens.h Engine.swift Model.swift UI.swift "$temp/Lens.o" -o "$temp/LensFix"
mv -f "$temp/LensFix" "$app/Contents/MacOS/LensFix"
codesign --force --sign - "$app"
codesign --verify --strict "$app"
echo "Built $app"
