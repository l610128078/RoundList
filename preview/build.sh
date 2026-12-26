#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
sdk=${ANDROID_HOME:?Set ANDROID_HOME}
bt="$sdk/build-tools/35.0.0"
api="$sdk/platforms/android-35/android.jar"
mkdir -p out/preview/classes
"$bt/aapt2" compile --dir preview/res -o out/preview/res.zip
"$bt/aapt2" link -I "$api" --manifest preview/AndroidManifest.xml --min-sdk-version 23 --target-sdk-version 34 -o out/preview/raw.apk out/preview/res.zip
javac -source 8 -target 8 -encoding UTF-8 -bootclasspath "$api:$bt/core-lambda-stubs.jar" -d out/preview/classes app/src/main/java/ca/pkay/rcloneexplorer/openlist/*.java
"$bt/d8" --lib "$api" --min-api 23 --output out/preview $(find out/preview/classes -name '*.class')
zip -qj out/preview/raw.apk out/preview/classes.dex
"$bt/zipalign" -f 4 out/preview/raw.apk out/OpenList-Preview-unsigned.apk
