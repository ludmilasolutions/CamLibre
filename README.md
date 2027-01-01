# CamLibre — Centro Profesional y Privado de Monitoreo de Cámaras Wi-Fi e IP para Android

Aplicación nativa de Android en Java (Android 8.0–15 / API 26–35), **100% gratuita (USD 0), sin publicidad, sin rastreadores, sin telemetría, sin cuentas ni nube obligatoria**, diseñada con foco en privacidad, control local, gestión inteligente de recursos y experiencia de usuario profesional.

> **Transparencia de verificación:** CamLibre separa estrictamente los niveles de certificación. La compilación, análisis estático y **66/66 suites automatizadas (JVM + Device Lab loopback)** están aprobadas; la ejecución en Android real (`MediaCodec`, batería, térmica) y la validación en cámaras físicas (`KEUB GXF-59`, ONVIF, RTSP, ESP32-CAM) permanecen pendientes (`ANDROID_RUNTIME_BLOCKED` en el servidor CI sin KVM). Consultá [Validación Android Runtime](docs/testing/ANDROID-RUNTIME-VALIDATION.md) y el [Hardware Validation Kit 2.0](docs/HARDWARE-VALIDATION.md).

## Novedades principales en v1.3.0 (Multi-Camera Command Center & Smart Resource Manager)

- **Centro de Comando Multicámara (Navegación en 4 secciones):**
  - Nueva pestaña **Monitoreo** (`Cámaras | Monitoreo | Grabaciones | Ajustes`) con distribuciones responsivas de **1, 2, 4, 6, 9 y 16 posiciones** (vertical y horizontal), preservación de relación de aspecto y estados honestos por tarjeta (`LIVE` únicamente tras frame real renderizado; excedentes marcados como *Limitada por recursos*).
  - **Grupos y Escenas persistentes** (`MonitoringGroupRepository`) con favoritos, reordenamiento y borrado no destructivo (eliminar un grupo nunca elimina las cámaras guardadas).
  - **Focus Mode (`StreamActivity`):** apertura limpia desde cualquier tarjeta pausando previamente la cuadrícula (cero conexiones duplicadas) y botones `◀` / `▶` para cambiar rápidamente entre cámaras del grupo.
- **Smart Resource Manager 1.0:**
  - `DeviceCapabilityProfiler` evalúa RAM, núcleos CPU, decodificadores hardware `MediaCodec` (con descuento conservador), batería y estado térmico para clasificar dinámicamente (`LIMITED`, `STANDARD`, `ADVANCED`, `HIGH_PERFORMANCE`).
  - **5 perfiles operativos:** `Automático` (predeterminado), `Ahorro máximo`, `Equilibrado`, `Alto rendimiento` y `Personalizado` (acotado al techo seguro del hardware).
  - **Protección térmica y de batería (`ThermalProtectionManager`):** escalamiento progresivo en 5 niveles y recuperación gradual con cooldown de 15 s.
- **Control inteligente de decodificadores, calidad, red y audio:**
  - `DecoderPool` con desalojo por prioridad que protege grabaciones activas y guardia anti-bucle (pausa tras 3 fallos consecutivos) + `SurfaceRegistry` generacional.
  - `AdaptiveQualityController` (prioridad de 6 niveles, sub-streams reales sin inventarlos, histéresis de 10 s y congelamiento durante grabación).
  - `StreamScheduler` con inicio escalonado (180 ms/slot), backoff exponencial con jitter ±20% y **cero reintentos automáticos** ante errores de autenticación, certificado TLS o firmware cifrado.
  - `MultiCameraAudioManager`: todas las cámaras inician silenciadas, audio selectivo de **1 sola cámara a la vez** (nunca mezcla, nunca solicita micrófono).
- **Hardware Validation Kit 2.0:**
  - Exportación local sanitizada desde **Ajustes → Exportar informe de Validación Hardware** (sin contraseñas ni tokens) + script ADB gratuito [`scripts/android-runtime-validate.sh`](scripts/android-runtime-validate.sh).
- **Base sólida preservada (Missions 00–02):**
  - Motor Universal 2.0 (ONVIF 1.0, RTSP/RTSPS 2.0, V380 2.0, HTTP/MJPEG 2.0), Design System 1.0 (Oscuro/Claro WCAG 2.2 AA, ES-AR/EN), App Lock + `FLAG_SECURE`, cifrado **AES-256-GCM (Android Keystore)**, **0 dependencias externas**, **5 permisos mínimos** y APK de solo **`281.840 bytes` (~275 KiB)**.

## Compilación, QA reproducible (66 suites) y validación ADB

```bash
chmod +x build.sh scripts/run-qa.sh scripts/android-runtime-validate.sh
./scripts/run-qa.sh                                                # Secretos, -Xlint:all, 66 suites QA + Device Lab + APK debug
./build.sh --mode debug                                            # Compila build/apk/CamLibre-v1.3.0-debug.apk + .sha256
./scripts/android-runtime-validate.sh build/apk/CamLibre-v1.3.0-release.apk  # Validación real en teléfono Android por USB/ADB
```

Para firma de producción (`--mode release`), consultá [docs/BUILD-AND-SIGNING.md](docs/BUILD-AND-SIGNING.md).

## Documentación

- **Arquitectura Multicámara y Recursos (Mission 03):**
  - [Multi-Camera Engine](docs/architecture/MULTI-CAMERA-ENGINE.md) | [Smart Resource Manager](docs/architecture/SMART-RESOURCE-MANAGER.md) | [Decoder Pool & Surface Registry](docs/architecture/DECODER-POOL.md)
  - [Stream Scheduler & Health](docs/architecture/STREAM-SCHEDULER.md) | [Adaptive Quality](docs/architecture/ADAPTIVE-QUALITY.md) | [Multi-Camera UX](docs/design/MULTI-CAMERA-UX.md)
  - [Device Profiling](docs/performance/DEVICE-PROFILING.md) | [Benchmark Results](docs/performance/BENCHMARK-RESULTS.md)
  - [Android Runtime Validation](docs/testing/ANDROID-RUNTIME-VALIDATION.md) | [Multi-Camera Device Lab](docs/testing/MULTI-CAMERA-DEVICE-LAB.md) | [Hardware Validation Kit 2.0](docs/HARDWARE-VALIDATION.md)
- **Diseño, UX y Accesibilidad (Mission 02):**
  - [Design System 1.0](docs/design/DESIGN-SYSTEM.md) | [Identidad de Marca](docs/design/BRAND-IDENTITY.md) | [Arquitectura UI](docs/design/UI-ARCHITECTURE.md)
  - [Inventario de Pantallas](docs/design/SCREEN-INVENTORY.md) | [Flujos de Usuario](docs/design/USER-FLOWS.md) | [Accesibilidad WCAG 2.2 AA](docs/design/ACCESSIBILITY.md) | [Visual QA](docs/design/VISUAL-QA.md)
- **Motor Universal y Protocolos (Mission 01):**
  - [Universal Camera Engine 2.0](docs/architecture/UNIVERSAL-CAMERA-ENGINE.md) | [ONVIF](docs/protocols/ONVIF.md) | [RTSP/RTSPS](docs/protocols/RTSP.md) | [V380](docs/protocols/V380.md) | [HTTP/MJPEG](docs/protocols/MJPEG.md)
  - [21 Familias de Cámaras](docs/DEVICE-COMPATIBILITY.md) | [Device Lab](docs/DEVICE-LAB.md) | [Matriz de Compatibilidad](docs/COMPATIBILITY-MATRIX.md)
- **Auditorías, Pruebas, Seguridad y Rendimiento:**
  - Mission 03: [Auditoría](docs/audit/MISSION-03-AUDIT.md) | [Pruebas QA (66/66)](docs/audit/MISSION-03-TEST-REPORT.md) | [Seguridad](docs/audit/MISSION-03-SECURITY-REPORT.md) | [Rendimiento](docs/audit/MISSION-03-PERFORMANCE.md)
  - Mission 02: [Auditoría](docs/audit/MISSION-02-AUDIT.md) | [Pruebas QA](docs/audit/MISSION-02-TEST-REPORT.md) | [Seguridad UI](docs/audit/MISSION-02-SECURITY-REPORT.md) | [Rendimiento](docs/audit/MISSION-02-PERFORMANCE.md)
  - Mission 01: [Auditoría](docs/audit/MISSION-01-AUDIT.md) | [Pruebas QA](docs/audit/MISSION-01-TEST-REPORT.md) | [Seguridad](docs/audit/MISSION-01-SECURITY-REPORT.md) | [Rendimiento](docs/audit/MISSION-01-PERFORMANCE.md)
  - Mission 00: [Auditoría](docs/audit/MISSION-00-AUDIT.md) | [Seguridad](docs/audit/SECURITY-REPORT.md) | [Pruebas](docs/audit/TEST-REPORT.md)
- **Proyecto:** [Roadmap](docs/ROADMAP.md) | [Changelog](CHANGELOG.md) | [Seguridad](SECURITY.md)
