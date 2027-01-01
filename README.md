# CamLibre — Visor Universal Local de Cámaras Wi-Fi e IP para Android

Aplicación nativa de Android en Java (Android 8.0–15 / API 26–35), **100% gratuita (USD 0), sin publicidad, sin rastreadores, sin telemetría y sin nube obligatoria**, diseñada para gestionar cámaras IP y Wi-Fi propias o expresamente autorizadas en tu red local.

> **Aviso de transparencia y compatibilidad:** CamLibre **no** promete compatibilidad universal con cámaras cerradas de nube ni afirma certificación física donde aún no se realizaron pruebas en hardware real. Consultá el [Registro de Compatibilidad de 21 Familias](docs/DEVICE-COMPATIBILITY.md) y la [Matriz de Compatibilidad](docs/COMPATIBILITY-MATRIX.md) para distinguir claramente entre verificación en simulación (`VERIFIED_SIMULATION`), compatibilidad documentada (`DOCUMENTED_COMPATIBILITY`) y hardware físico pendiente (`KEUB GXF-59` y otras).

## Novedades principales en v1.1.0 (Universal Camera Engine 2.0)

- **Arquitectura modular Universal Camera Engine 2.0:**
  - Desacoplamiento total entre la UI Android (`MainActivity`, `StreamActivity`) y los protocolos mediante `CameraEngine`, `ProtocolAdapter`, `CameraSession`, `CameraConnectionManager`, `ConnectionStateMachine` (12 estados), `CameraCapabilities` y `MediaPipeline`.
  - **Controles fieles a capacidades reales:** la interfaz muestra únicamente controles que el dispositivo realmente soporta (PTZ, Zoom, Presets, Luz, Audio, HD/SD, Grabación MP4).
- **ONVIF Engine 1.0 (estándares abiertos, `VERIFIED_SIMULATION`):**
  - WS-Discovery seguro contra XXE, Device Management (`GetSystemDateAndTime`, `GetDeviceInformation`, `GetServices`, `GetCapabilities`), Media (`GetProfiles`, `GetStreamUri`, `GetSnapshotUri`) y PTZ (`GetStatus`, `ContinuousMove`, `RelativeMove`, `AbsoluteMove`, `Stop` garantizado al cerrar, `GetPresets`, `GotoPreset`).
  - Autenticación `WS-Security UsernameToken`, HTTP Basic y HTTP Digest; protección XXE/DTD (tope 512 KB y profundidad 32); validación estricta de host en `XAddr`/`StreamUri` y validación TLS del sistema.
- **RTSP Engine 2.0 (`VERIFIED_SIMULATION`):**
  - RTSP sobre TCP intercalado + **RTSPS sobre TLS** (con validación estricta de certificados y hostname), **IPv6 (`[::1]`)**, H.264 y H.265, audio **G.711 A-law (`PCMA`) / μ-law (`PCMU`)**, streams principal y secundario, recuperación ante pérdida de paquetes y cambios de resolución.
- **V380 Engine 2.0 y HTTP/HTTPS MJPEG Engine 2.0 (`VERIFIED_SIMULATION`):**
  - Adaptadores independientes con sondeo rápido antes de guardar, autenticación HTTP Digest, control de FPS, límites de memoria (4 MB / 4096 px), bloqueo de redirecciones cross-host y detección explícita de firmwares V380 cifrados (`0x9c`, sin eludir cifrado propietario).
- **Smart Device Discovery & Smart Camera Onboarding:**
  - Escaneo restringido a redes locales privadas RFC 1918 con 5 niveles de confianza (`Dispositivo detectado` → `Stream verificado`).
  - Asistente de incorporación con 6 modos (Wi-Fi, Detectar por IP, ONVIF, RTSP/RTSPS, V380, HTTP/MJPEG), botón **Probar conexión** antes de guardar y mensajes de error claros.
  - **Nunca cambia automáticamente de protocolo ante credenciales rechazadas (`AUTH_FAILED`).**
- **Seguridad y privacidad preservadas de Mission 00:**
  - Contraseñas cifradas en reposo con **Android Keystore (AES-256-GCM)**, migración automática sin pérdidas desde `v1.0.0`/`v1.0.1`, `allowBackup="false"`, URLs y diagnósticos sanitizados.
  - Grabaciones MP4 (**solo video, sin audio**) validadas con `Mp4IntegrityChecker` y guardadas de forma atómica con `MediaStore` (`IS_PENDING`).

## Compilación y Device Lab (38 suites QA)

```bash
chmod +x build.sh scripts/run-qa.sh
./scripts/run-qa.sh          # Escaneo de secretos, -Xlint:all, 38 suites QA + Device Lab y APK debug
./build.sh --mode debug      # Compila build/apk/CamLibre-v1.1.0-debug.apk + .sha256
```

Para compilación de producción (`--mode release`), consultá [docs/BUILD-AND-SIGNING.md](docs/BUILD-AND-SIGNING.md).

## Documentación técnica

- **Arquitectura y protocolos:**
  - [Universal Camera Engine 2.0](docs/architecture/UNIVERSAL-CAMERA-ENGINE.md) | [Arquitectura base](docs/ARCHITECTURE.md)
  - [ONVIF Engine 1.0](docs/protocols/ONVIF.md) | [RTSP Engine 2.0](docs/protocols/RTSP.md) | [V380 Engine 2.0](docs/protocols/V380.md) | [HTTP/MJPEG Engine 2.0](docs/protocols/MJPEG.md)
- **Compatibilidad, laboratorio y validación física:**
  - [Registro de 21 Familias de Cámaras](docs/DEVICE-COMPATIBILITY.md)
  - [Matriz de Compatibilidad](docs/COMPATIBILITY-MATRIX.md)
  - [Device Lab & Simulators](docs/DEVICE-LAB.md)
  - [Hardware Validation Kit (`KEUB GXF-59` y otras)](docs/HARDWARE-VALIDATION.md)
- **Auditoría, seguridad, pruebas y rendimiento:**
  - Mission 01: [Auditoría](docs/audit/MISSION-01-AUDIT.md) | [Pruebas QA](docs/audit/MISSION-01-TEST-REPORT.md) | [Seguridad](docs/audit/MISSION-01-SECURITY-REPORT.md) | [Rendimiento](docs/audit/MISSION-01-PERFORMANCE.md)
  - Mission 00: [Auditoría](docs/audit/MISSION-00-AUDIT.md) | [Seguridad](docs/audit/SECURITY-REPORT.md) | [Pruebas QA](docs/audit/TEST-REPORT.md)
- **Operación y proyecto:**
  - [Compilación y Firma](docs/BUILD-AND-SIGNING.md) | [Roadmap](docs/ROADMAP.md) | [Changelog](CHANGELOG.md) | [Política de Seguridad](SECURITY.md)
