# CamLibre — Matriz de Compatibilidad (v1.3.0)

**Última actualización:** Mission 03 (`v1.3.0`, `versionCode=5`)  
**Política de veracidad:** Distingue estrictamente los 5 niveles de certificación: Implementación, Verificación Automatizada (JVM/Device Lab), Validación Android Runtime (emulador/ADB), Validación Física en Cámaras y Certificación de Rendimiento Multicámara Real.

---

## 1. Compatibilidad por versión de Android

| Versión Android | API Level | Compilación (`minSdk 26` / `targetSdk 35`) | Pruebas automatizadas (66/66 suites) | Validación Android Runtime | Hardware físico |
|---|---|---|---|---|---|
| Android 8.0 / 8.1 | 26–27 | Verificado (`aapt2` / `d8`, Adaptive Icon + `KeyguardManager`) | `PASS` | `ANDROID_RUNTIME_BLOCKED` (sin KVM/ADB en VM) | Pendiente |
| Android 9 | 28 | Verificado | `PASS` | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| Android 10–11 | 29–30 | Verificado (`MediaStore` + `BiometricPrompt` + `PowerManager` Thermal API 29+) | `PASS` | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| Android 12–13 | 31–33 | Verificado (`SplashScreen` v31 + icono monocromático) | `PASS` | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| Android 14–15 | 34–35 | Verificado (`compileSdk 35`, `targetSdk 35`, Edge-to-Edge `WindowInsets`) | `PASS` | `ANDROID_RUNTIME_BLOCKED` | Pendiente |

---

## 2. Compatibilidad por subsistema (v1.3.0)

| Subsistema | Nivel 1: Implementación | Nivel 2: QA Automatizada (JVM/Lab) | Nivel 3: Android Runtime | Nivel 4–5: Hardware & Rendimiento Real |
|---|---|---|---|---|
| **Cifrado AES-256-GCM + Migración `v1.0.0 → v1.3.0`** | Completo | `PASS` (JVM) | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| **ONVIF 1.0 + RTSP/RTSPS 2.0 + V380 2.0 + HTTP/MJPEG 2.0** | Completo | `VERIFIED_SIMULATION` (Device Lab) | `ANDROID_RUNTIME_BLOCKED` | Pendiente (`KEUB GXF-59` y otras) |
| **Design System 1.0 (Dark/Light WCAG 2.2 AA) + i18n EN/ES-AR** | Completo | `PASS` (contraste + paridad XML 100%) | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| **Multi-Camera Engine (`MultiCameraManager`, `DecoderPool`, `SurfaceRegistry`, `StreamScheduler`, `AdaptiveQualityController`, `MultiCameraAudioManager`, `MonitoringGroupRepository`)** | Completo | `PASS` (16/16 suites + Device Lab multiprotocolo + 401 isolation) | `ANDROID_RUNTIME_BLOCKED` | Pendiente (`MediaCodec` HW por chipset) |
| **Smart Resource Manager 1.0 (`DeviceCapabilityProfiler`, `ResourceBudgetManager`, `ThermalProtectionManager`)** | Completo | `PASS` (5 perfiles, clamping `CUSTOM`, escalamiento 0→4, histéresis 15s) | `ANDROID_RUNTIME_BLOCKED` | Pendiente (RAM/térmica/batería 15–60 min) |
| **Command Center 4 Tabs + Focus Mode (`StreamActivity` Prev/Next) + Hardware Validation Export** | Completo | Compilado (`-Xlint:all` 0 warnings) + sanitización `PASS` | `ANDROID_RUNTIME_BLOCKED` | Pendiente |

Ver las **21 familias de cámaras evaluadas** en [`docs/DEVICE-COMPATIBILITY.md`](DEVICE-COMPATIBILITY.md), el estado de validación Android en [`docs/testing/ANDROID-RUNTIME-VALIDATION.md`](testing/ANDROID-RUNTIME-VALIDATION.md) y la guía física en [`docs/HARDWARE-VALIDATION.md`](HARDWARE-VALIDATION.md).
