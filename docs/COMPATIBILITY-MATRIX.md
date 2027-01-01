# CamLibre — Matriz de Compatibilidad (v1.2.0)

**Última actualización:** Mission 02 (`v1.2.0`, `versionCode=4`)  
**Política de veracidad:** Distingue estrictamente entre pruebas automatizadas JVM/Device Lab, emulador Android y hardware físico real.

---

## 1. Compatibilidad por versión de Android

| Versión Android | API Level | Compilación (`minSdk 26` / `targetSdk 35`) | Pruebas automatizadas (50/50 suites) | Emulador Android | Hardware físico |
|---|---|---|---|---|---|
| Android 8.0 / 8.1 | 26–27 | Verificado (`aapt2` / `d8`, Adaptive Icon + `KeyguardManager`) | `PASS` | Pendiente (sin KVM/emulador en VM) | Pendiente |
| Android 9 | 28 | Verificado | `PASS` | Pendiente | Pendiente |
| Android 10–11 | 29–30 | Verificado (`MediaStore` + `BiometricPrompt`) | `PASS` | Pendiente | Pendiente |
| Android 12–13 | 31–33 | Verificado (`SplashScreen` v31 + icono monocromático) | `PASS` | Pendiente | Pendiente |
| Android 14–15 | 34–35 | Verificado (`compileSdk 35`, `targetSdk 35`, Edge-to-Edge `WindowInsets`) | `PASS` | Pendiente | Pendiente |

---

## 2. Compatibilidad por subsistema

| Subsistema | Pruebas automatizadas | Emulador Android | Hardware físico |
|---|---|---|---|
| **Cifrado AES-256-GCM + Migración `v1.0.0 -> v1.2.0`** | `PASS` (JVM) | Pendiente | Pendiente |
| **ONVIF 1.0 + RTSP/RTSPS 2.0 + V380 2.0 + HTTP/MJPEG 2.0** | `VERIFIED_SIMULATION` (Device Lab) | Pendiente | Pendiente (`KEUB GXF-59` y otras) |
| **Design System 1.0 (Dark/Light WCAG 2.2 AA) + i18n EN/ES-AR** | `PASS` (contraste + paridad XML + `aapt2`) | Pendiente | Pendiente |
| **Organización, Preferencias, `PreviewCacheManager`, `RecordingsRepository`** | `PASS` (JVM) | Pendiente | Pendiente |
| **Live Player (`MediaCodec`, `PixelCopy`, Gestos, `BiometricPrompt`, TalkBack)** | Compilado y verificado estáticamente (`-Xlint:all` 0 warnings) | Pendiente | Pendiente |

Ver las **21 familias de cámaras evaluadas** en [`docs/DEVICE-COMPATIBILITY.md`](DEVICE-COMPATIBILITY.md) y la guía física en [`docs/HARDWARE-VALIDATION.md`](HARDWARE-VALIDATION.md).
