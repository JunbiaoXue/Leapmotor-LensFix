#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
BT="${BT:-$ANDROID_HOME/build-tools/35.0.0}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
keytool -genkeypair -alias test -keyalg RSA -validity 2 -dname CN=CI -keystore "$work/test.p12" -storepass ephemeral
for name in LensFix-unsigned LensFix-test; do
  "$BT/apksigner" sign --ks "$work/test.p12" --ks-pass pass:ephemeral --out "$work/test.apk" "dist/android/$name.apk"
  adb install -r "$work/test.apk"
  if [[ "$name" == LensFix-unsigned ]]; then
    adb shell am start -W -n io.lensfix.app/.MainActivity
    sleep 2
    adb shell pidof io.lensfix.app
    adb shell am force-stop io.lensfix.app
  fi
done
adb shell am instrument -w io.lensfix.app/.Smoke | tee dist/android/test.log
if ! grep -q LENSFIX_OK dist/android/test.log; then
  adb logcat -d -t 350
  exit 1
fi
adb pull /sdcard/Android/data/io.lensfix.app/files/preview.png dist/android/preview.png
