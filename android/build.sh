#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
BT="${BT:-$ANDROID_HOME/build-tools/35.0.0}"
JAR="${JAR:-$ANDROID_HOME/platforms/android-35/android.jar}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work"/{gen,classes,dex} dist/android
name=LensFix-unsigned
sources=(android/src/io/lensfix/app/*.java)
args=(-I "$JAR")
cp android/AndroidManifest.xml "$work/AndroidManifest.xml"
if [[ "${TEST_BUILD:-0}" == 1 ]]; then
  name=LensFix-test
  sources+=(android/tests/Smoke.java)
  args+=(-A android/tests/fixtures)
  sed 's|</manifest>|<instrumentation android:name="io.lensfix.app.Smoke" android:targetPackage="io.lensfix.app"/></manifest>|' android/AndroidManifest.xml > "$work/AndroidManifest.xml"
fi
"$BT/aapt2" compile --dir android/res -o "$work/resources.zip"
"$BT/aapt2" link -o "$work/base.apk" --manifest "$work/AndroidManifest.xml" --java "$work/gen" "${args[@]}" "$work/resources.zip"
javac --release 8 -encoding UTF-8 -cp "$JAR" -d "$work/classes" "$work/gen/io/lensfix/app/R.java" "${sources[@]}"
jar cf "$work/program.jar" -C "$work/classes" .
"$BT/d8" --lib "$JAR" --min-api 29 --output "$work/dex" "$work/program.jar"
(cd "$work/dex" && zip -q -0 "$work/base.apk" classes.dex)
"$BT/zipalign" -f 4 "$work/base.apk" "dist/android/$name.apk"
