# CamLibre — Mission 01 Test Report

**Versión evaluada:** `v1.1.0` (`versionCode=3`)  
**Entorno de ejecución:** Ubuntu 24.04 Linux, OpenJDK `21.0.13`, Android SDK `35` (`build-tools/35.0.0`)  
**Comando reproducible:** `./scripts/run-qa.sh`

---

## 1. Resumen de resultados reales

| Bloque QA | Resultado | Detalle |
|---|---|---|
| **QA 1/5 — Escaneo de secretos y claves privadas** | `PASS` | 0 keystores/claves versionadas, 0 contraseñas hardcodeadas. |
| **QA 2/5 — Compilación debug + `-Xlint:all` + `apksigner`** | `PASS` | 0 errores, 0 warnings, firma v2+v3 verificada (`136,546 bytes`). |
| **QA 3/5 — Guarda de firma release sin credenciales** | `PASS` | `./build.sh --mode release` aborta correctamente si faltan env vars. |
| **QA 4/5 — Mission 00 Regression Suite (`ProtocolUnitTests`)** | `22 / 22 PASS` | 0 regresiones en criptografía, migración, sanitización, RTSP, V380, MJPEG, MP4 y discovery. |
| **QA 4/5 — Mission 01 Engine & Device Lab (`Mission01EngineTests`)** | `16 / 16 PASS` | Cobertura completa de ONVIF, RTSPS/TLS, H.265, G.711, IPv6, V380, MJPEG, Registry, Discovery, Onboarding, Connection Manager, Concurrencia y Perf. |
| **QA 5/5 — Metadatos APK (`aapt2 dump badging`)** | `PASS` | `versionCode='3'`, `versionName='1.1.0'`, `minSdkVersion='26'`, `targetSdkVersion='35'`, 5 permisos mínimos. |
| **Release Build & Upgrade Cert Check** | `PASS` | `CamLibre-v1.1.0-release.apk` (`136,546 bytes`), certificado SHA-256 idéntico a `v1.0.0`/`v1.0.1`. |
| **Pruebas instrumentadas en emulador Android** | `NO EJECUTADO` | Sin binario/imagen AVD de emulador Android instalado en esta VM. |
| **Validación en hardware físico (`KEUB GXF-59` y otras)** | `PENDIENTE` | Requiere teléfono Android y cámara física en LAN (ver `docs/HARDWARE-VALIDATION.md`). |

**Total automatizado aprobado:** **38 / 38 suites (`100%`)**.

---

## 2. Detalle de las 16 nuevas suites de Mission 01

1. `testOnvifFullDeviceMediaPtzFlow` — Valida `GetSystemDateAndTime`, `GetDeviceInformation`, `GetServices`, `GetCapabilities`, `GetProfiles` (principal H.264 1080p + secundario H.265 360p), `GetStreamUri`, `GetSnapshotUri`, PTZ (`GetStatus`, `ContinuousMove`, `RelativeMove`, `AbsoluteMove`, `Stop`, `GetPresets`, `GotoPreset`) y capacidades resultantes.
2. `testOnvifDigestAndWsSecurityAuth` — Valida encabezado `WS-Security PasswordDigest`, desafío HTTP Digest `401 -> 200`, y clasificación `AUTH_FAILED` en HTTP `401` y SOAP `NotAuthorized`.
3. `testOnvifXmlSecurityXxeDtdSizeDepth` — Verifica rechazo de payloads XXE (`<!DOCTYPE`/`<!ENTITY`), XML > 512 KB, profundidad > 32 niveles y XML malformado en servidor simulado.
4. `testOnvifUntrustedXAddrAndExternalEndpointBlocked` — Verifica bloqueo `UNAUTHORIZED_ENDPOINT` cuando `GetServices` devuelve `XAddr` hacia host externo y sanitización de `XAddrs` en WS-Discovery.
5. `testOnvifSlowTimeoutCleanFailure` — Verifica fallo acotado `TIMEOUT` ante servidor lento sin cuelgues.
6. `testUntrustedTlsCertificatesRejectedEverywhere` — Verifica que `OnvifClient` (`https://`), `RtspClient` (`rtsps://`) y `MjpegClient` (`https://`) rechazan certificados autofirmados no confiables con `CERTIFICATE_ERROR`.
7. `testRtspH265AndG711AudioAndIpv6` — Valida decodificadores G.711 A-law/μ-law, RTSP H.265 + pista de audio PCMU intercalada `2-3`, y conectividad IPv6 `[::1]`.
8. `testRtspPacketLossRecoveryAndResolutionChange` — Verifica descarte de FU-A corrupto por brecha de secuencia, recuperación en el siguiente IDR limpio y entrega de SPS/PPS actualizados en cambio de resolución.
9. `testV380AdapterProbeAndErrorClassification` — Valida probe Etapa 1 (`hasPtz=true`), rechazo permanente `1012` (`AUTH_FAILED`) y detección permanente de firmware cifrado `0x9c`.
10. `testMjpegAdapterProbeDigestAndRedirectProtection` — Valida probe multipart MJPEG, snapshot JPEG con HTTP Digest y bloqueo `UNAUTHORIZED_ENDPOINT` ante redirección a otro host.
11. `testCameraCompatibilityRegistry21Families` — Verifica las 21 familias, fuentes técnicas obligatorias, búsquedas por fabricante (`KEUB`, `ESP32`, `Tuya`, `UBox`, `A9`) y que **0** familias declaren `VERIFIED_HARDWARE` falsamente.
12. `testConnectionStateMachineAndNoFallbackOnAuthFailed` — Verifica transiciones de estado, orden de preferencia (`ONVIF` antes que `RTSP`) y **prohibición estricta de cambiar de protocolo ante `AUTH_FAILED`**.
13. `testSmartDiscoveryConfidenceAndAuthentication` — Verifica niveles de confianza y promoción `IDENTIFIED_CAMERA -> STREAM_VERIFIED` tras sondeo autenticado.
14. `testSmartOnboardingAndV100ProfileMigration` — Verifica `SmartOnboardingController.testAndEnrich` en modo `AUTO_BY_IP`, enriquecimiento de perfil, persistencia cifrada AES-256-GCM en `CameraStore` y preservación de `verifiedCapabilities`.
15. `testConcurrencyCancellationAndPtzStopGuarantee` — Verifica mapa multi-sesión (2 cámaras simultáneas), envío de comando PTZ y garantía de envío automático de `PTZ:Stop` al cerrar sesiones.
16. `testMeasurablePerformanceBaseline` — Mide latencias reales en loopback, rendimiento de decodificación G.711, uso de heap JVM y delta de hilos (`0`).
