# CamLibre — Matriz de Compatibilidad (v1.1.0)

**Última actualización:** Mission 01 (`v1.1.0`, `versionCode=3`)  
**Regla de transparencia:** Cada capacidad distingue explícitamente entre verificación automatizada en JVM/Device Lab, emulador Android, hardware físico y estado pendiente. **No se declara compatibilidad universal ni certificación física donde no existe evidencia real.**

---

## 1. Compatibilidad por versión de Android

| Versión Android | API Level | Compilación (`minSdk 26` / `targetSdk 35`) | Pruebas automatizadas JVM + Device Lab | Emulador Android | Hardware físico |
|---|---|---|---|---|---|
| Android 8.0 / 8.1 | 26–27 | Verificado (`aapt2` / `d8`) | Verificado (38/38 suites) | Pendiente (sin emulador en VM) | Pendiente |
| Android 9 | 28 | Verificado (`aapt2` / `d8`) | Verificado (38/38 suites) | Pendiente | Pendiente |
| Android 10–13 | 29–33 | Verificado (`aapt2` / `d8`) | Verificado (38/38 suites) | Pendiente | Pendiente |
| Android 14–15 | 34–35 | Verificado (`compileSdk 35`, `targetSdk 35`) | Verificado (38/38 suites) | Pendiente | Pendiente |

---

## 2. Compatibilidad por protocolo y subsistema

| Subsistema / Protocolo | Pruebas automatizadas (JVM + Device Lab) | Emulador Android | Hardware físico | Notas |
|---|---|---|---|---|
| **Almacenamiento AES-256-GCM + Migración v1.0.0 → v1.1.0** | `VERIFIED_SIMULATION` (Keystore provider inyectado) | Pendiente | Pendiente | Preserva perfiles ante fallos de Keystore. |
| **ONVIF Engine 1.0 (WS-Discovery, Device, Media, PTZ, Presets)** | `VERIFIED_SIMULATION` | Pendiente | Pendiente | Subconjunto abierto documentado; no es certificación oficial ONVIF. |
| **RTSP 2.0 TCP (H.264, H.265, Basic/Digest, IPv6, G.711)** | `VERIFIED_SIMULATION` | Pendiente | Pendiente | Recuperación tras pérdida de paquetes FU-A verificada. |
| **RTSPS / ONVIF HTTPS / HTTPS MJPEG (TLS estricto)** | `VERIFIED_SIMULATION` | Pendiente | Pendiente | Rechazo de certificados no confiables verificado contra TLS server real. |
| **V380 Engine 2.0 (LAN TCP 8800, clásicos/v31, detección `0x9c`)** | `VERIFIED_SIMULATION` | Pendiente | Pendiente (`KEUB GXF-59`) | Sin evasión de cifrado propietario. |
| **HTTP/MJPEG & Snapshots (multipart, Digest, anti-redirect)** | `VERIFIED_SIMULATION` | Pendiente | Pendiente (`ESP32-CAM`) | Protección de memoria y dimensiones verificada. |
| **Decodificador MediaCodec + Grabación MP4** | Parcial (parsers Annex-B + `Mp4IntegrityChecker` verificados en JVM) | Pendiente | Pendiente | `MediaCodec`/`MediaMuxer` reales requieren Android runtime. |
| **Audio IMA-ADPCM + G.711 A-law/μ-law** | Decodificadores PCM verificados en JVM | Pendiente | Pendiente | Salida `AudioTrack` requiere dispositivo Android. |
| **Smart Discovery + Smart Onboarding + Connection Manager** | `VERIFIED_SIMULATION` | Pendiente | Pendiente | Prohibición de fallback en `AUTH_FAILED` y `PTZ:Stop` garantizado verificados. |

---

## 3. Compatibilidad por fabricante / familia de cámaras

Ver detalle completo de las **21 familias evaluadas** en [`docs/DEVICE-COMPATIBILITY.md`](DEVICE-COMPATIBILITY.md) y el procedimiento de validación física en [`docs/HARDWARE-VALIDATION.md`](HARDWARE-VALIDATION.md).
