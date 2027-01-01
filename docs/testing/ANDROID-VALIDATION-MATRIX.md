# CamLibre — Android Validation Matrix (`v2.0.0 RC`)

## 1. Diagnóstico del entorno de validación

- **Host:** Ubuntu 24.04 Linux x86_64 (`6.18.65`), 4 vCPU, 15 GiB RAM, ~85 GB libres.
- **Toolchain:** OpenJDK 21, Android SDK Platform 35, Build-Tools 35.0.0, ADB 37.0.1.
- **Aceleración KVM (`/dev/kvm`):** No disponible.
- **Android Emulator / AVDs:** No instalados / no viables sin KVM.
- **Dispositivos físicos ADB:** `0` conectados.
- **Clasificación honesta:** **`ANDROID_RUNTIME_BLOCKED`**.

---

## 2. Matriz de validación por subsistema

| Subsistema / Capacidad | Nivel de certificación actual | Evidencia | Pendiente en hardware físico |
|---|---|---|---|
| Compilación APK (`aapt2`, `d8`, `zipalign`, `apksigner`) | `STATIC_VERIFIED` | `build/apk/CamLibre-v2.0.0-{debug,release}.apk` | Instalación y actualización in-place vía ADB |
| Protocolos RTSP / RTSPS / ONVIF / V380 / MJPEG | `INTEGRATION_VERIFIED` | Device Lab simuladores locales (`Mission01EngineTests`) | Validación con firmware físico (KEUB GXF-59, Tapo, Hikvision, etc.) |
| Flujo NVR Headless → SegmentWriter → Índice → Timeline → Playback | `INTEGRATION_VERIFIED` | `Mission04NvrTests`, `Mission041IntegrationTests` | Validación real con `MediaCodec` + `MediaMuxer` + `MediaExtractor` |
| Integridad profunda MP4 (`TRACK_AND_SAMPLE_VERIFIED`) | `UNIT_TEST_VERIFIED` (estructural) / `HARDWARE_REQUIRED` (pistas reales) | `Mp4IntegrityChecker` | Lectura de muestras reales en Android `MediaExtractor` |
| Detección local de movimiento, zonas y pre-buffer | `UNIT_TEST_VERIFIED` | `Mission05LocalAiTests` (8 suites) | Validación en vivo con iluminación real día/noche |
| Acceso remoto seguro (LAN → VPN → TLS) y respaldo cifrado | `INTEGRATION_VERIFIED` | `Mission06RemoteAccessTests` (8 suites) | Prueba en red celular real + túnel WireGuard/Tailscale |
| Android Keystore AES-256-GCM y App Lock | `UNIT_TEST_VERIFIED` (lógica) / `HARDWARE_REQUIRED` (Keystore HW) | `ProtocolUnitTests`, `Mission02UiUxTests` | Ejecución en Android 8–15 con Keystore real |
| UI, Dark/Light, rotación, `ForegroundRecordingService`, `MediaStore` | `STATIC_VERIFIED` / `ANDROID_RUNTIME_BLOCKED` | `Mission02UiUxTests`, `Mission03MultiCamTests` | Ejecución visual y capturas reales con `./scripts/android-runtime-validate.sh` |
| Prueba de resistencia prolongada (horas de grabación) | `NOT_TESTED` (`HARDWARE_REQUIRED`) | — | Ejecución en teléfono físico conectado a cargador |
