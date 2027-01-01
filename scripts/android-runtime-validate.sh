#!/usr/bin/env bash
set -euo pipefail

# CamLibre Zero-Cost Android Runtime Validation Script (Fase B)
# Runs real installation, launch, logcat crash check, dumpsys meminfo, and UI screenshots
# whenever an authorized physical Android device or KVM-accelerated emulator is attached via ADB.

APK_PATH="${1:-build/apk/CamLibre-v1.3.0-debug.apk}"
OUT_DIR="${2:-docs/screenshots/mission-03}"
ADB="${ANDROID_HOME:-/opt/android-sdk}/platform-tools/adb"

if [[ ! -x "$ADB" ]]; then
  echo "[BLOCKED] ADB no encontrado en $ADB" >&2
  exit 2
fi

DEVICES=$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1}')
if [[ -z "$DEVICES" ]]; then
  echo "[ANDROID_RUNTIME_BLOCKED] No hay dispositivos físicos ni emuladores conectados por ADB."
  echo "Conectá un teléfono Android autorizado con Depuración USB o iniciá un AVD con KVM y volvé a ejecutar:"
  echo "  ./scripts/android-runtime-validate.sh $APK_PATH"
  exit 3
fi

DEVICE=$(echo "$DEVICES" | head -n1)
echo "=== Validación Android Runtime en dispositivo: $DEVICE ==="
"$ADB" -s "$DEVICE" shell getprop ro.product.model
"$ADB" -s "$DEVICE" shell getprop ro.build.version.release
"$ADB" -s "$DEVICE" shell getprop ro.build.version.sdk

echo "[1/5] Instalando $APK_PATH..."
"$ADB" -s "$DEVICE" install -r "$APK_PATH"

echo "[2/5] Limpiando logcat y lanzando MainActivity..."
"$ADB" -s "$DEVICE" logcat -c
"$ADB" -s "$DEVICE" shell am start -W -n com.camlibre.app/.ui.MainActivity
sleep 3

echo "[3/5] Capturando pantalla real en $OUT_DIR/01-main-runtime.png..."
mkdir -p "$OUT_DIR"
"$ADB" -s "$DEVICE" exec-out screencap -p > "$OUT_DIR/01-main-runtime.png"

echo "[4/5] Midiendo memoria PSS real (dumpsys meminfo)..."
"$ADB" -s "$DEVICE" shell dumpsys meminfo com.camlibre.app | head -n 30

echo "[5/5] Verificando ausencia de FATAL EXCEPTION en logcat..."
if "$ADB" -s "$DEVICE" logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime.*com\.camlibre\.app"; then
  echo "[FAIL] Se detectó un crash en runtime!" >&2
  exit 1
fi
echo "[ANDROID_RUNTIME_VERIFIED] Arranque limpio, sin crashes y captura real guardada."
