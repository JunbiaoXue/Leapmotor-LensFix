#!/bin/zsh
set -eu
media="${1:?Pass the directory produced by build-media.sh}"
media="${media:A}"
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
version=$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' src/Info.plist)
mkdir -p dist "$work/root"
OUTPUT_DIR="$work/root" ./build.sh
app="$work/root/零跑镜头矫正.app"
licenses="$app/Contents/Resources/Licenses"
mkdir -p "$app/Contents/Helpers" "$licenses"
for tool in ffmpeg ffprobe; do
    cp "$media/$tool" "$app/Contents/Helpers/$tool"
    if otool -L "$media/$tool" | tail -n +2 | grep -vE '^[[:space:]]+(/usr/lib/|/System/Library/)'; then
        echo "Unexpected external dependency in $tool" >&2
        exit 1
    fi
    codesign --verify --strict "$app/Contents/Helpers/$tool"
done
cp LICENSE scripts/THIRD_PARTY.txt "$media/FFmpeg-GPLv2.txt" "$media/x264-COPYING.txt" "$licenses/"
codesign --force --sign - "$app"
codesign --verify --strict --deep "$app"
pkgbuild --analyze --root "$work/root" "$work/components.plist"
plutil -replace 0.BundleIsRelocatable -bool NO "$work/components.plist"
plutil -replace 0.BundleOverwriteAction -string upgrade "$work/components.plist"
pkgbuild --root "$work/root" --install-location /Applications --component-plist "$work/components.plist" \
    --identifier local.lensfix.leapvideo.pkg --version "$version" --ownership recommended "$work/LensFix.pkg"
cat > "$work/requirements.plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict>
<key>arch</key><array><string>arm64</string></array>
<key>os</key><array><string>14.0</string></array>
</dict></plist>
PLIST
productbuild --product "$work/requirements.plist" --package "$work/LensFix.pkg" \
    "dist/LensFix-$version-macOS-arm64.pkg"
