#!/usr/bin/env bash
set -euo pipefail

# CamLibre Reproducible Android Build & Signing Script
# Usage:
#   ./build.sh                  # builds debug APK (ephemeral debug keystore)
#   ./build.sh --mode debug     # explicit debug build
#   ./build.sh --mode release   # signed release build (requires env vars, never auto-generates key)

MODE="debug"
VERSION_CODE="${CAMLIBRE_VERSION_CODE:-10}"
VERSION_NAME="${CAMLIBRE_VERSION_NAME:-2.0.0}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --mode)
      MODE="${2:-}"
      shift 2
      ;;
    --version-code)
      VERSION_CODE="${2:-}"
      shift 2
      ;;
    --version-name)
      VERSION_NAME="${2:-}"
      shift 2
      ;;
    -h|--help)
      echo "Uso: $0 [--mode debug|release] [--version-code N] [--version-name X.Y.Z]"
      echo ""
      echo "Variables requeridas para --mode release:"
      echo "  CAMLIBRE_KEYSTORE      Ruta al archivo .jks existente (nunca se regenera automáticamente)"
      echo "  CAMLIBRE_KEY_ALIAS     Alias de la clave en el keystore"
      echo "  CAMLIBRE_STORE_PASS    Contraseña del keystore"
      echo "  CAMLIBRE_KEY_PASS      Contraseña de la clave privada"
      exit 0
      ;;
    *)
      echo "Argumento desconocido: $1" >&2
      exit 1
      ;;
  esac
done

if [[ "$MODE" != "debug" && "$MODE" != "release" ]]; then
  echo "Error: --mode debe ser 'debug' o 'release' (recibido: $MODE)" >&2
  exit 1
fi

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
SDK_ROOT="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS="$SDK_ROOT/build-tools/35.0.0"
ANDROID_JAR="$SDK_ROOT/platforms/android-35/android.jar"

if [[ ! -f "$ANDROID_JAR" || ! -x "$BUILD_TOOLS/aapt2" ]]; then
  echo "Error: Android SDK 35 no encontrado en $SDK_ROOT" >&2
  exit 1
fi

SRC_DIR="$ROOT_DIR/app/src/main/java"
RES_DIR="$ROOT_DIR/app/src/main/res"
MANIFEST="$ROOT_DIR/app/src/main/AndroidManifest.xml"

BUILD_DIR="$ROOT_DIR/build"
GEN_DIR="$BUILD_DIR/gen"
OBJ_DIR="$BUILD_DIR/obj"
RES_FLAT_DIR="$BUILD_DIR/res_flat"
DEX_DIR="$BUILD_DIR/dex"
APK_DIR="$BUILD_DIR/apk"

rm -rf "$GEN_DIR" "$OBJ_DIR" "$RES_FLAT_DIR" "$DEX_DIR"
mkdir -p "$GEN_DIR" "$OBJ_DIR" "$RES_FLAT_DIR" "$DEX_DIR" "$APK_DIR"

echo "=== CamLibre Build ($MODE) v$VERSION_NAME (code $VERSION_CODE) ==="

echo "[1/6] Compilando recursos con aapt2..."
"$BUILD_TOOLS/aapt2" compile --dir "$RES_DIR" -o "$RES_FLAT_DIR/resources.zip"

echo "[2/6] Enlazando recursos y generando R.java..."
"$BUILD_TOOLS/aapt2" link \
  -I "$ANDROID_JAR" \
  --manifest "$MANIFEST" \
  --min-sdk-version 26 \
  --target-sdk-version 35 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  --java "$GEN_DIR" \
  -o "$APK_DIR/CamLibre-${MODE}-unaligned.apk" \
  "$RES_FLAT_DIR/resources.zip"

echo "[3/6] Compilando código Java (bytecode JVM 11)..."
JAVA_FILES=$(find "$SRC_DIR" "$GEN_DIR" -name "*.java" | sort)
javac --release 11 \
  -Xlint:all,-serial \
  -cp "$ANDROID_JAR" \
  -d "$OBJ_DIR" \
  $JAVA_FILES

echo "[4/6] Convirtiendo clases a DEX con d8..."
CLASS_FILES=$(find "$OBJ_DIR" -name "*.class" | sort)
"$BUILD_TOOLS/d8" \
  --lib "$ANDROID_JAR" \
  --min-api 26 \
  --output "$DEX_DIR" \
  $CLASS_FILES

echo "[5/6] Empaquetando classes.dex y alineando APK..."
(cd "$DEX_DIR" && zip -q -X -u "$APK_DIR/CamLibre-${MODE}-unaligned.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 \
  "$APK_DIR/CamLibre-${MODE}-unaligned.apk" \
  "$APK_DIR/CamLibre-${MODE}-aligned.apk"

echo "[6/6] Firmando APK ($MODE)..."
if [[ "$MODE" == "debug" ]]; then
  DEBUG_KS="${CAMLIBRE_DEBUG_KEYSTORE:-$BUILD_DIR/debug.keystore}"
  DEBUG_ALIAS="androiddebugkey"
  DEBUG_PASS="${CAMLIBRE_DEBUG_PASS:-android}"
  if [[ ! -f "$DEBUG_KS" ]]; then
    keytool -genkeypair \
      -keystore "$DEBUG_KS" \
      -storepass "$DEBUG_PASS" \
      -keypass "$DEBUG_PASS" \
      -alias "$DEBUG_ALIAS" \
      -keyalg RSA \
      -keysize 2048 \
      -validity 3650 \
      -dname "CN=Android Debug, O=CamLibre Dev, C=AR" >/dev/null 2>&1
    chmod 600 "$DEBUG_KS"
  fi
  FINAL_APK="$APK_DIR/CamLibre-v${VERSION_NAME}-debug.apk"
  CAMLIBRE_SIGN_STORE_PASS="$DEBUG_PASS" CAMLIBRE_SIGN_KEY_PASS="$DEBUG_PASS" \
  "$BUILD_TOOLS/apksigner" sign \
    --ks "$DEBUG_KS" \
    --ks-key-alias "$DEBUG_ALIAS" \
    --ks-pass "env:CAMLIBRE_SIGN_STORE_PASS" \
    --key-pass "env:CAMLIBRE_SIGN_KEY_PASS" \
    --out "$FINAL_APK" \
    "$APK_DIR/CamLibre-${MODE}-aligned.apk"
else
  : "${CAMLIBRE_KEYSTORE:?Error: definir CAMLIBRE_KEYSTORE para compilación release}"
  : "${CAMLIBRE_KEY_ALIAS:?Error: definir CAMLIBRE_KEY_ALIAS para compilación release}"
  : "${CAMLIBRE_STORE_PASS:?Error: definir CAMLIBRE_STORE_PASS para compilación release}"
  : "${CAMLIBRE_KEY_PASS:?Error: definir CAMLIBRE_KEY_PASS para compilación release}"

  if [[ ! -f "$CAMLIBRE_KEYSTORE" ]]; then
    echo "Error: el keystore de producción '$CAMLIBRE_KEYSTORE' no existe. Nunca se regenera automáticamente." >&2
    exit 1
  fi

  FINAL_APK="$APK_DIR/CamLibre-v${VERSION_NAME}-release.apk"
  "$BUILD_TOOLS/apksigner" sign \
    --ks "$CAMLIBRE_KEYSTORE" \
    --ks-key-alias "$CAMLIBRE_KEY_ALIAS" \
    --ks-pass "env:CAMLIBRE_STORE_PASS" \
    --key-pass "env:CAMLIBRE_KEY_PASS" \
    --out "$FINAL_APK" \
    "$APK_DIR/CamLibre-${MODE}-aligned.apk"
fi

echo "Verificando firma con apksigner..."
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$FINAL_APK"

SHA_FILE="${FINAL_APK}.sha256"
(cd "$(dirname "$FINAL_APK")" && sha256sum "$(basename "$FINAL_APK")") > "$SHA_FILE"

echo ""
echo "APK listo y verificado: $FINAL_APK"
echo "Tamaño exacto: $(stat -c%s "$FINAL_APK") bytes"
echo "SHA-256: $(cat "$SHA_FILE")"
