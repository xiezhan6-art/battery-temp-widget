#!/usr/bin/env bash
# Manual build chain: aapt2 + javac + d8 + zipalign + apksigner (no Gradle).
# Requires: JDK 17, Android SDK with build-tools 34.0.0 and platform android-34.
# Set ANDROID_SDK to your SDK root (default: /tmp/android-sdk).
set -euo pipefail

SRC_DIR="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK:-/tmp/android-sdk}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
OUT="$SRC_DIR/build"
APK_OUT="${1:-$SRC_DIR/battery-temp.apk}"
KEYSTORE="$SRC_DIR/debug.keystore"

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

# 1. Compile resources
"$BT/aapt2" compile --dir "$SRC_DIR/res" -o "$OUT/res.zip"

# 2. Link resources + manifest, generate R.java
"$BT/aapt2" link -o "$OUT/base.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$SRC_DIR/AndroidManifest.xml" \
    --java "$OUT/gen" \
    "$OUT/res.zip"

# 3. Compile Java (pure Java, no AndroidX)
find "$SRC_DIR/src" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$ANDROID_JAR" \
    -d "$OUT/classes" @"$OUT/sources.txt"

# 4. Dex
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$OUT/dex" @"$OUT/classes.txt"

# 5. Add classes.dex to APK, align, sign (debug key)
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
    keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android \
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Android Debug,O=Android,C=US"
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android \
    --key-pass pass:android --out "$APK_OUT" "$OUT/aligned.apk"

echo "Built: $APK_OUT"
"$BT/apksigner" verify --verbose "$APK_OUT"
