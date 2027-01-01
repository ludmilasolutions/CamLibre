#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
SDK_ROOT="${ANDROID_HOME:-/opt/android-sdk}"
ANDROID_JAR="$SDK_ROOT/platforms/android-35/android.jar"

cd "$ROOT_DIR"

echo "=== [QA 1/5] Escaneo de secretos y claves privadas versionadas ==="
if git ls-files | grep -iE '\.(jks|keystore|p12|pfx|pem|key)$'; then
  echo "ERROR: Se detectó un archivo de clave privada versionado en Git!" >&2
  exit 1
fi
if grep -rnE 'camlibre''123|storepass[[:space:]]+[^"$]|keypass[[:space:]]+[^"$]|BEGIN (RSA |EC |)PRIVATE KEY' \
    app/ build.sh tests/ .github/ 2>/dev/null; then
  echo "ERROR: Se detectó un posible secreto o contraseña de firma hardcodeada!" >&2
  exit 1
fi
echo "[OK] Sin secretos ni keystores versionados."

echo ""
echo "=== [QA 2/5] Validación de compilación debug y análisis estático (-Xlint:all) ==="
./build.sh --mode debug

echo ""
echo "=== [QA 3/5] Validación de guarda release sin variables de entorno ==="
if (unset CAMLIBRE_KEYSTORE CAMLIBRE_KEY_ALIAS CAMLIBRE_STORE_PASS CAMLIBRE_KEY_PASS && ./build.sh --mode release >/dev/null 2>&1); then
  echo "ERROR: build.sh --mode release debería fallar sin variables de firma!" >&2
  exit 1
fi
echo "[OK] build.sh --mode release rechaza correctamente firmas sin credenciales explícitas."

echo ""
echo "=== [QA 4/5] Compilación y ejecución de 119 suites QA (3 final + 22 M00 + 16 M01 + 12 M02 + 16 M03 + 20 M04 + 8 M04.1 + 8 M05 + 8 M06 + 6 M07) ==="
rm -rf build/test_stubs build/test_obj
mkdir -p build/test_stubs build/test_obj
javac --release 11 -d build/test_stubs tests/stubs/org/json/*.java
javac --release 11 -Xlint:all,-serial \
  -cp "build/test_stubs:$ANDROID_JAR:build/obj" \
  -d build/test_obj \
  tests/lab/*.java tests/ProtocolUnitTests.java tests/Mission01EngineTests.java tests/Mission02UiUxTests.java tests/Mission03MultiCamTests.java tests/Mission04NvrTests.java tests/Mission041IntegrationTests.java tests/Mission05LocalAiTests.java tests/Mission06RemoteAccessTests.java tests/Mission07ReleaseCertTests.java tests/FinalIntegrationTests.java
echo "--- Mission 00 Regression Suite (22 suites) ---"
java -cp "build/test_stubs:build/test_obj:build/obj:$ANDROID_JAR" ProtocolUnitTests
echo ""
echo "--- Mission 01 Universal Engine & Device Lab Suite (16 suites) ---"
java -cp "build/test_stubs:build/test_obj:build/obj:$ANDROID_JAR" Mission01EngineTests
echo ""
echo "--- Mission 02 UI/UX, Accessibility, i18n & Storage Suite (12 suites) ---"
java -cp "build/test_stubs:build/test_obj:build/obj:$ANDROID_JAR" Mission02UiUxTests
echo ""
echo "--- Mission 03 Multi-Camera Command Center, Device Lab & Benchmarks Suite (16 suites) ---"
java -cp "build/test_stubs:build/test_obj:build/obj:$ANDROID_JAR" Mission03MultiCamTests
echo ""
echo "--- Mission 04 Local NVR Engine, Recording Device Lab, Fault-Injection & Benchmarks Suite (20 suites) ---"
java -cp "build/test_stubs:build/test_obj:build/obj:$ANDROID_JAR" Mission04NvrTests
echo ""
echo "--- Mission 04.1 End-to-End NVR Integration & Reliability Suite (8 suites) ---"
java -cp "build/test_stubs:build/test_obj:build/obj:$ANDROID_JAR" Mission041IntegrationTests
echo ""
echo "--- Mission 05 Local Intelligence Engine & Motion Detection Suite (8 suites) ---"
java -cp "build/test_stubs:build/test_obj:build/obj:$ANDROID_JAR" Mission05LocalAiTests
echo ""
echo "--- Mission 06 Secure Remote Access & Encrypted Config Backup Suite (8 suites) ---"
java -cp "build/test_stubs:build/test_obj:build/obj:$ANDROID_JAR" Mission06RemoteAccessTests
echo ""
echo "--- Mission 07 v2.0.0 RC Release Certification & Documentation Audit Suite (6 suites) ---"
java -cp "build/test_stubs:build/test_obj:build/obj:$ANDROID_JAR" Mission07ReleaseCertTests

echo ""
java -cp "build/test_stubs:build/test_obj:build/obj:$ANDROID_JAR" FinalIntegrationTests
echo ""
echo "=== [QA 5/5] Verificación de metadatos del APK con aapt2 ==="
"$SDK_ROOT/build-tools/35.0.0/aapt2" dump badging build/apk/CamLibre-v2.0.0-debug.apk | head -n 30
echo ""
echo "=== TODAS LAS VERIFICACIONES QA COMPLETADAS CON ÉXITO ==="
