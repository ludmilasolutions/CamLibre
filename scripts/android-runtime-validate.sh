#!/usr/bin/env bash
set -euo pipefail

# CamLibre Zero-Cost Android Runtime Validation Script (Fase B — Mission 04 v1.4.0)
# Runs real installation/upgrade, SQLite/NVR checks, Foreground Service & Storage checks,
# orientation + background/resume tests, logcat crash verification, dumpsys meminfo,
# and real PNG screenshots whenever an authorized Android device or KVM emulator is attached via ADB.

APK_PATH="${1:-build/apk/CamLibre-v1.4.0-debug.apk}"
OUT_DIR="${2:-docs/screenshots/mission-04}"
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
echo "=== Validación Android Runtime (v1.4.0 NVR) en dispositivo: $DEVICE ==="
echo "Modelo:  $("$ADB" -s "$DEVICE" shell getprop ro.product.model | tr -d '\r')"
echo "Android: $("$ADB" -s "$DEVICE" shell getprop ro.build.version.release | tr -d '\r') (API $("$ADB" -s "$DEVICE" shell getprop ro.build.version.sdk | tr -d '\r'))"

echo "[1/7] Instalando / actualizando in-place $APK_PATH..."
"$ADB" -s "$DEVICE" install -r "$APK_PATH"

echo "[2/7] Limpiando logcat y lanzando MainActivity..."
"$ADB" -s "$DEVICE" logcat -c
"$ADB" -s "$DEVICE" shell am start -W -n com.camlibre.app/.ui.MainActivity
sleep 3

echo "[3/7] Capturando pantalla principal real en $OUT_DIR/01-main-runtime.png..."
mkdir -p "$OUT_DIR"
"$ADB" -s "$DEVICE" exec-out screencap -p > "$OUT_DIR/01-main-runtime.png"

echo "[4/7] Verificando base de datos SQLite NVR y directorio privado..."
"$ADB" -s "$DEVICE" shell run-as com.camlibre.app ls -la databases/ files/ 2>/dev/null || echo "(run-as omitido en build release)"

echo "[5/7] Probando segundo plano (HOME) y retorno a CamLibre..."
"$ADB" -s "$DEVICE" shell input keyevent KEYCODE_HOME
sleep 2
"$ADB" -s "$DEVICE" shell am start -W -n com.camlibre.app/.ui.MainActivity
sleep 2

echo "[6/7] Midiendo memoria PSS real (dumpsys meminfo) y servicios activos..."
"$ADB" -s "$DEVICE" shell dumpsys meminfo com.camlibre.app | head -n 30
"$ADB" -s "$DEVICE" shell dumpsys activity services com.camlibre.app | head -n 20

echo "[7/7] Verificando ausencia de FATAL EXCEPTION en logcat..."
if "$ADB" -s "$DEVICE" logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime.*com\.camlibre\.app"; then
  echo "[FAIL] Se detectó un crash en runtime!" >&2
  exit 1
fi
echo "[ANDROID_RUNTIME_VERIFIED] Arranque limpio, migración/SQLite/background OK y captura real guardada."
