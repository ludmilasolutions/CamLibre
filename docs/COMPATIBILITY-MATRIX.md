# CamLibre — Matriz de Compatibilidad (v1.4.0)

**Última actualización:** Mission 04 (`v1.4.0`, `versionCode=6`)  
**Política de veracidad:** Distingue los 7 niveles de certificación: Implementación, QA Automatizada (JVM/Lab), Validación Multimedia Android, Validación Física de Cámaras, Grabación Prolongada, Integridad/Recuperación y Rendimiento NVR.

---

## 1. Compatibilidad por versión de Android

| Versión Android | API Level | Compilación (`minSdk 26` / `targetSdk 35`) | QA Automatizada (86/86 suites) | Android Runtime (`MediaMuxer`/`SQLite`/`FGS`) | Hardware físico |
|---|---|---|---|---|---|
| Android 8.0 / 8.1 | 26–27 | Verificado (`aapt2`/`d8`, `CamLibreFileProvider`, FGS `NotificationChannel`) | `PASS` | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| Android 9 | 28 | Verificado (`FOREGROUND_SERVICE`) | `PASS` | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| Android 10–11 | 29–30 | Verificado (`MediaStore IS_PENDING`, `BiometricPrompt`, `FOREGROUND_SERVICE_TYPE_DATA_SYNC`) | `PASS` | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| Android 12–13 | 31–33 | Verificado (`SplashScreen` v31, `POST_NOTIFICATIONS`, FGS restrictions handling) | `PASS` | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| Android 14–15 | 34–35 | Verificado (`compileSdk 35`, `targetSdk 35`, `FOREGROUND_SERVICE_DATA_SYNC`, Edge-to-Edge) | `PASS` | `ANDROID_RUNTIME_BLOCKED` | Pendiente |

---

## 2. Compatibilidad por subsistema NVR (v1.4.0)

| Subsistema | Implementación | QA Automatizada (JVM/Lab) | Android Runtime Real | Hardware & Prolongado (15m–24h) |
|---|---|---|---|---|
| **Local NVR Engine 1.0 (`SegmentWriter` H.264/H.265 remux sin decodificador)** | Completo | `PASS` (86/86) | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| **Finalización Atómica 11 pasos + Fault-Injection + `RecordingRecoveryManager`** | Completo | `PASS` (fallos inyectados en cada etapa; 0 borrados prematuros) | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| **SQLite WAL (`RecordingDatabase` 12 tablas) + `RecordingIndexRepository`** | Completo | `PASS` (paginación, SQLi, reconciliación) | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| **Timeline, `PlaybackEngine` & `PlaybackActivity` (0.5x–4x + multi-cam fallback)** | Completo | `PASS` | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| **Storage Budget, Forecast, Retention Opt-in, Protected, Bookmarks, Export & `CamLibreFileProvider`** | Completo | `PASS` (path traversal, URI, opt-in, inmunidad protegidos) | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| **Audio en MP4 (AAC directo vs G.711/ADPCM video-only honesto) y MJPEG** | Completo | `PASS` | `ANDROID_RUNTIME_BLOCKED` | Pendiente |
| **Contratos Mission 05 (`Mission05Contracts`, 0 modelos, 0 biometría)** | Completo | `PASS` | N/A | Planificado Mission 05 |

Ver también [`docs/DEVICE-COMPATIBILITY.md`](DEVICE-COMPATIBILITY.md) (21 familias), [`docs/testing/ANDROID-RUNTIME-VALIDATION.md`](testing/ANDROID-RUNTIME-VALIDATION.md) y [`docs/HARDWARE-VALIDATION.md`](HARDWARE-VALIDATION.md).
