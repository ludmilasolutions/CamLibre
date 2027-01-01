# CamLibre — Plataforma Local y Privada de Monitoreo, NVR y Grabación de Cámaras IP/Wi-Fi para Android

Aplicación nativa de Android en Java (Android 8.0–15 / API 26–35), **100% gratuita (USD 0), sin publicidad, sin rastreadores, sin telemetría, sin cuentas ni nube obligatoria**, con **0 dependencias externas**.

> **Transparencia de certificación:** La implementación completa (Misiones 00 a 07), compilación Android SDK 35, análisis estático (`-Xlint:all` 0 warnings) y **116/116 suites QA automatizadas (JVM + Device Lab + Integración End-to-End + Inyección de fallos + Seguridad)** están aprobadas (`INTEGRATION_VERIFIED`). La validación en runtime Android real (`MediaCodec`/`MediaMuxer`/`MediaExtractor`/`SQLite`/`ForegroundService`) y con hardware físico (`KEUB GXF-59`, ONVIF, RTSP, MJPEG) permanece pendiente (`ANDROID_RUNTIME_BLOCKED` / `HARDWARE_REQUIRED`) hasta su ejecución en un teléfono físico. Consultá el [Production Readiness Report](docs/audit/PRODUCTION-READINESS-REPORT.md) y la [Matriz de Validación Android](docs/testing/ANDROID-VALIDATION-MATRIX.md).

## Novedades principales en v2.0.0 RC (Missions 04.1 – 07)

- **Integración NVR End-to-End (`v1.4.1`, Mission 04.1):** flujo real `Cámara → ProtocolAdapter → CameraSession → MediaPipeline.EncodedFrameTap → LocalNvrEngine → SegmentWriter → SegmentFinalizer → SQLite → Timeline → Playback` con grabación headless sin `Surface`, nombres a prueba de colisiones, finalización asíncrona fuera del hilo principal, recuperación segura que nunca toca archivos activos, evaluador vivo de programaciones (`evaluateSchedulesTick`) y aplicación automática de Intelligent Storage 2.0.
- **Inteligencia Local y Detección de Movimiento (`v1.5.0`, Mission 05):** `com.camlibre.app.ai.*` con `MotionDetector` local en dispositivo (supresión de cambios de iluminación, IR-cut y ruido nocturno), `DetectionZoneManager` (zonas de interés e ignoradas), `EventDeduplicator`, `SmartAlertManager` con throttling adaptativo térmico/batería y `EventRecordingCoordinator` con buffer pre-evento estrictamente acotado. **Cero nube y cero reconocimiento facial/biométrico.**
- **Acceso Remoto Seguro y Respaldo Cifrado (`v1.6.0`, Mission 06):** `RemoteAccessManager` con prioridad `LAN → VPN privada (WireGuard/Tailscale) → TLS autorizado` (desactivado por defecto, validación TLS estricta, ahorro de datos móviles, cero UPnP/apertura de puertos) y `EncryptedConfigBackupManager` (`PBKDF2WithHmacSHA256` 100k iteraciones + `AES-256-GCM`, cero contraseñas en texto plano, cero grabaciones privadas).
- **Certificación v2.0.0 RC (`v2.0.0`, Mission 07):** auditoría final de código y seguridad, manual de usuario, guía de solución de problemas, política de privacidad, inventario de 0 dependencias externas y **116 / 116 suites QA** automatizadas.

## Compilación, QA reproducible (116 suites) y validación ADB

```bash
chmod +x build.sh scripts/run-qa.sh scripts/android-runtime-validate.sh
./scripts/run-qa.sh                                                         # Secretos, -Xlint:all, 116 suites QA + Device Labs + APK debug
./build.sh --mode debug                                                     # Compila build/apk/CamLibre-v2.0.0-debug.apk + .sha256
./scripts/android-runtime-validate.sh build/apk/CamLibre-v2.0.0-release.apk # Validación real en teléfono Android por USB/ADB
```

Para firma de producción (`--mode release`), consultá [docs/BUILD-AND-SIGNING.md](docs/BUILD-AND-SIGNING.md).

## Documentación

- **Manuales y Gobernanza (v2.0.0 RC):**
  - [Manual de Usuario](docs/USER-MANUAL.md) | [Solución de Problemas](docs/TROUBLESHOOTING.md) | [Política de Privacidad](PRIVACY-POLICY.md) | [Licencias y Dependencias (0)](LICENSES-AND-DEPENDENCIES.md) | [Seguridad](SECURITY.md)
- **Informes Maestros de Certificación (Mission 07):**
  - [Master Mission Final Audit](docs/audit/MASTER-MISSION-FINAL-AUDIT.md) | [Production Readiness Report](docs/audit/PRODUCTION-READINESS-REPORT.md) | [Android Validation Matrix](docs/testing/ANDROID-VALIDATION-MATRIX.md) | [Final Security Report](docs/security/FINAL-SECURITY-REPORT.md) | [Final Performance Report](docs/performance/FINAL-PERFORMANCE-REPORT.md)
- **Arquitectura, NVR, Multicámara y Compatibilidad:**
  - [Local NVR Engine](docs/architecture/LOCAL-NVR-ENGINE.md) | [Multi-Camera Engine](docs/architecture/MULTI-CAMERA-ENGINE.md) | [Universal Camera Engine](docs/architecture/UNIVERSAL-CAMERA-ENGINE.md) | [Design System](docs/design/DESIGN-SYSTEM.md) | [Matriz de Compatibilidad](docs/COMPATIBILITY-MATRIX.md) | [Hardware Validation Kit 3.0](docs/HARDWARE-VALIDATION.md)
- **Proyecto:** [Roadmap](docs/ROADMAP.md) | [Changelog](CHANGELOG.md)
