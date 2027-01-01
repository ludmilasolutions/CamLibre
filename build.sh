#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
SDK_ROOT="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS="$SDK_ROOT/build-tools/35.0.0"
ANDROID_JAR="$SDK_ROOT/platforms/android-35/android.jar"

SRC_DIR="$ROOT_DIR/app/src/main/java"
RES_DIR="$ROOT_DIR/app/src/main/res"
MANIFEST="$ROOT_DIR/app/src/main/AndroidManifest.xml"

BUILD_DIR="$ROOT_DIR/build"
GEN_DIR="$BUILD_DIR/gen"
OBJ_DIR="$BUILD_DIR/obj"
RES_FLAT_DIR="$BUILD_DIR/res_flat"
DEX_DIR="$BUILD_DIR/dex"
APK_DIR="$BUILD_DIR/apk"
KEYSTORE="$BUILD_DIR/camlibre-release.jks"

rm -rf "$GEN_DIR" "$OBJ_DIR" "$RES_FLAT_DIR" "$DEX_DIR" "$APK_DIR"
mkdir -p "$GEN_DIR" "$OBJ_DIR" "$RES_FLAT_DIR" "$DEX_DIR" "$APK_DIR"

echo "[1/6] Compilando recursos con aapt2..."
"$BUILD_TOOLS/aapt2" compile --dir "$RES_DIR" -o "$RES_FLAT_DIR/resources.zip"

echo "[2/6] Enlazando recursos y generando R.java..."
"$BUILD_TOOLS/aapt2" link \
  -I "$ANDROID_JAR" \
  --manifest "$MANIFEST" \
  --min-sdk-version 26 \
  --target-sdk-version 35 \
  --version-code 1 \
  --version-name "1.0.0" \
  --java "$GEN_DIR" \
  -o "$APK_DIR/CamLibre-unaligned.apk" \
  "$RES_FLAT_DIR/resources.zip"

echo "[3/6] Compilando código Java (bytecode JVM 11)..."
JAVA_FILES=$(find "$SRC_DIR" "$GEN_DIR" -name "*.java")
javac --release 11 \
  -cp "$ANDROID_JAR" \
  -d "$OBJ_DIR" \
  $JAVA_FILES

echo "[4/6] Convirtiendo clases a DEX con d8..."
CLASS_FILES=$(find "$OBJ_DIR" -name "*.class")
"$BUILD_TOOLS/d8" \
  --lib "$ANDROID_JAR" \
  --min-api 26 \
  --output "$DEX_DIR" \
  $CLASS_FILES

echo "[5/6] Empaquetando classes.dex y alineando APK..."
(cd "$DEX_DIR" && zip -q -u "$APK_DIR/CamLibre-unaligned.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 \
  "$APK_DIR/CamLibre-unaligned.apk" \
  "$APK_DIR/CamLibre-aligned.apk"

echo "[6/6] Firmando APK con clave local..."
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass camlibre123 \
    -keypass camlibre123 \
    -alias camlibre \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "CN=CamLibre, OU=Local, O=CamLibre, L=Buenos Aires, S=BA, C=AR" >/dev/null 2>&1
fi

FINAL_APK="$APK_DIR/CamLibre-v1.0.apk"
"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias camlibre \
  --ks-pass pass:camlibre123 \
  --key-pass pass:camlibre123 \
  --out "$FINAL_APK" \
  "$APK_DIR/CamLibre-aligned.apk"

"$BUILD_TOOLS/apksigner" verify --verbose "$FINAL_APK"

echo ""
echo "APK listo y verificado: $FINAL_APK"
ls -lh "$FINAL_APK"
