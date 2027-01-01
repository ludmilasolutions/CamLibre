# Licencias e Inventario de Dependencias — CamLibre v2.0.0 RC

## 1. Inventario de dependencias externas

**Total de dependencias externas de terceros: `0` (cero).**

CamLibre v2.0.0 RC está construido exclusivamente sobre:

| Componente | Tipo | Licencia / Origen | Costo adicional |
|---|---|---|---|
| **Android SDK Platform 35** (`android.jar`, API 26–35) | SDK oficial del sistema operativo | Apache License 2.0 (AOSP) | USD 0 |
| **Java 11 bytecode / OpenJDK 21 toolchain** | Compilador y runtime estándar | GPLv2 with Classpath Exception | USD 0 |
| **Android Build Tools 35.0.0** (`aapt2`, `d8`, `zipalign`, `apksigner`) | Herramientas de compilación oficiales | Apache License 2.0 (AOSP) | USD 0 |
| **GitHub Actions (`ubuntu-latest`)** | CI automatizado dentro de cuota gratuita | Cuota gratuita de GitHub | USD 0 |

No se utilizan:
- SDKs de publicidad ni analítica.
- Librerías comerciales o de código cerrado.
- FFmpeg, OpenCV, TensorFlow Lite, Firebase, Google Play Services ni frameworks híbridos (Flutter/React Native/WebView).
- Servicios cloud pagos ni APIs de IA de terceros.

---

## 2. Verificación automatizada

El inventario de cero dependencias externas se verifica automáticamente en `tests/Mission07ReleaseCertTests.java` y en cada ejecución del pipeline CI (`.github/workflows/ci.yml`), comprobando la ausencia de archivos `.jar`/`.aar` de terceros o configuraciones Gradle/Maven con dependencias externas dentro del repositorio.
