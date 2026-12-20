#!/usr/bin/env bash
# Manual APK build without Gradle: aapt2 + javac + d8 + zipalign + apksigner.
set -euo pipefail

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
BUILD_TOOLS="$SDK/build-tools/34.0.0"
[ -d "$BUILD_TOOLS" ] || BUILD_TOOLS="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
PLATFORM="$SDK/platforms/android-34"
[ -d "$PLATFORM" ] || PLATFORM="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)"
ANDROID_JAR="$PLATFORM/android.jar"
echo "build-tools: $BUILD_TOOLS"
echo "platform:    $PLATFORM"

rm -rf build
mkdir -p build/classes build/dex

# 1) Link resources + manifest into an unsigned APK skeleton
"$BUILD_TOOLS/aapt2" compile --dir app/src/main/res -o build/res.zip
"$BUILD_TOOLS/aapt2" link \
  -o build/unsigned.apk \
  -R build/res.zip \
  -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --min-sdk-version 26 --target-sdk-version 28 \
  --version-code 2 --version-name 1.1

# 2) Compile Java
javac -source 8 -target 8 -classpath "$ANDROID_JAR" \
  -d build/classes \
  app/src/main/java/com/sherif/ffpass/MainActivity.java

# 3) Dex
"$BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api 26 \
  --output build/dex \
  $(find build/classes -name '*.class')

# 4) Add classes.dex to APK
cd build/dex && zip -q ../unsigned.apk classes.dex && cd ../..

# 5) Align + sign with a debug key (generated here, never committed)
"$BUILD_TOOLS/zipalign" -f 4 build/unsigned.apk build/aligned.apk
if [ ! -f build/debug.keystore ]; then
  keytool -genkeypair -keystore build/debug.keystore -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BUILD_TOOLS/apksigner" sign --ks build/debug.keystore \
  --ks-pass pass:android --key-pass pass:android \
  --out FirefoxPasswords.apk build/aligned.apk

"$BUILD_TOOLS/apksigner" verify FirefoxPasswords.apk
ls -lh FirefoxPasswords.apk
echo "OK: FirefoxPasswords.apk"
