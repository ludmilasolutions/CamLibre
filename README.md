# CamLibre — Plataforma Local y Privada de Monitoreo, NVR y Grabación de Cámaras IP/Wi-Fi para Android

Aplicación nativa de Android en Java (Android 8.0–15 / API 26–35), **100% gratuita (USD 0), sin publicidad, sin rastreadores, sin telemetría, sin cuentas ni nube obligatoria**, con **0 dependencias externas**.

> **Transparencia de certificación (7 niveles):** La implementación, compilación, análisis estático (`-Xlint:all` 0 warnings) y **86/86 suites QA automatizadas (JVM + Device Lab + Inyección de fallos)** están aprobadas. La validación real en Android (`MediaMuxer`/`MediaCodec`/`SQLite`/`ForegroundService`), pruebas físicas en cámaras (`KEUB GXF-59`, ONVIF, RTSP, MJPEG) y pruebas prolongadas (15m–24h) permanecen pendientes (`ANDROID_RUNTIME_BLOCKED` en el servidor CI sin KVM). Consultá [Validación Android Runtime](docs/testing/ANDROID-RUNTIME-VALIDATION.md) y el [Hardware Validation Kit 3.0](docs/HARDWARE-VALIDATION.md).

## Novedades principales en v1.4.0 (Local NVR Engine 1.0, Smart Recording & Playback)

- **CamLibre Local NVR Engine 1.0 (`com.camlibre.app.nvr.*`):**
  - **Grabación directa de stream (`SegmentWriter`):** remultiplexación H.264/H.265 a MP4 sin recodificar video y **sin ocupar decodificador hardware `MediaCodec`** al grabar sin pantalla. Guardia de timestamps monotónicos, rotación por keyframe (1/5/10/15/30/60 min, predeterminado 5 min) y rotación automática ante cambio de resolución o codec. Audio desactivado por defecto (AAC directo soportado; G.711/ADPCM reportados honestamente como solo video; MJPEG rechazado honestamente para MP4 crudo).
  - **Finalización atómica en 11 pasos (`SegmentFinalizer`) y Recuperación (`RecordingRecoveryManager`):** validación `ftyp + moov + mdat`, publicación atómica vía `.publishing`, preservación incondicional del temporal ante fallos (verificado con inyección de fallos en cada etapa) y recuperación sobre copia sin borrar irrecuperables sin autorización.
  - **Índice SQLite local WAL (`RecordingDatabase`, 12 tablas):** consultas paginadas parametrizadas (cero inyección SQL), cero contraseñas almacenadas y reconciliación disco ↔ índice.
  - **Programaciones (`RecordingScheduler`) y `ForegroundRecordingService`:** ventanas recurrentes con soporte real de cruce de medianoche (`22:00 → 06:00`), zona horaria, detección de solapamientos, servicio visible `dataSync` con botón *Detener todo* y `START_NOT_STICKY`.
- **Centro de Grabaciones (6 sub-secciones) y Reproductor Histórico (`PlaybackActivity`):**
  - **Resumen | Línea de tiempo | Archivos | Programaciones | Protegidos | Almacenamiento**, línea de tiempo con zoom (`Día`/`Hora`/`Minutos`), bloques de interrupción (`INTERRUPTION_GAP`), reproductor `0.5x–4x`, salto de segmentos, marcadores locales, exportación sin pérdida (`RecordingExportManager`) y compartición segura con `CamLibreFileProvider` (`content://`, solo lectura).
- **Almacenamiento Inteligente, Pronóstico y Retención Opt-in:**
  - `StorageBudgetManager` (1/5/10/25/50 GB acotados al espacio real, bloqueo de path traversal, **sin `MANAGE_EXTERNAL_STORAGE`**), `StorageForecastEngine` (autonomía conservadora +15% sobre segmentos reales), `RetentionPolicyManager` (opt-in explícito; nunca elimina grabaciones protegidas, activas ni archivos ajenos) y `ProtectedRecordingManager` (confirmación reforzada).
- **Smart Resource Manager 2.0 y Contratos Mission 05:**
  - Jerarquía de 8 prioridades (`SAFE_FINALIZATION` #1), presupuestos de disco/exportación/reproducción histórica (con fallback secuencial en hardware limitado) e interfaces extensibles `Mission05Contracts` sin modelos ni biometría facial.
- **APK liviano y verificado:** **`347.376 bytes` (~339 KiB)**, **0 dependencias externas**, **86/86 suites QA** y certificado original preservado.

## Compilación, QA reproducible (86 suites) y validación ADB

```bash
chmod +x build.sh scripts/run-qa.sh scripts/android-runtime-validate.sh
./scripts/run-qa.sh                                                         # Secretos, -Xlint:all, 86 suites QA + Device Labs + APK debug
./build.sh --mode debug                                                     # Compila build/apk/CamLibre-v1.4.0-debug.apk + .sha256
./scripts/android-runtime-validate.sh build/apk/CamLibre-v1.4.0-release.apk # Validación real en teléfono Android por USB/ADB
```

Para firma de producción (`--mode release`), consultá [docs/BUILD-AND-SIGNING.md](docs/BUILD-AND-SIGNING.md).

## Documentación

- **Local NVR, Grabación, Reproducción y Almacenamiento (Mission 04):**
  - [Local NVR Engine](docs/architecture/LOCAL-NVR-ENGINE.md) | [Recording Pipeline](docs/architecture/RECORDING-PIPELINE.md) | [Recording Database](docs/architecture/RECORDING-DATABASE.md) | [Segmented Recording](docs/architecture/SEGMENTED-RECORDING.md) | [Recording Recovery](docs/architecture/RECORDING-RECOVERY.md)
  - [Playback Engine](docs/architecture/PLAYBACK-ENGINE.md) | [Storage Manager](docs/architecture/STORAGE-MANAGER.md) | [Retention Policies](docs/architecture/RETENTION-POLICIES.md) | [Recording Scheduler](docs/architecture/RECORDING-SCHEDULER.md) | [Smart Resource Manager 2.0](docs/architecture/SMART-RESOURCE-MANAGER.md)
  - [Recording Center UX](docs/design/RECORDING-CENTER-UX.md) | [Smart Timeline](docs/design/SMART-TIMELINE.md) | [Recording Device Lab](docs/testing/RECORDING-DEVICE-LAB.md) | [NVR Benchmarks](docs/performance/NVR-BENCHMARKS.md) | [Hardware Validation Kit 3.0](docs/HARDWARE-VALIDATION.md)
- **Multicámara (Mission 03):** [Multi-Camera Engine](docs/architecture/MULTI-CAMERA-ENGINE.md) | [Decoder Pool](docs/architecture/DECODER-POOL.md) | [Stream Scheduler](docs/architecture/STREAM-SCHEDULER.md) | [Adaptive Quality](docs/architecture/ADAPTIVE-QUALITY.md) | [Multi-Camera UX](docs/design/MULTI-CAMERA-UX.md) | [Device Profiling](docs/performance/DEVICE-PROFILING.md) | [Benchmarks](docs/performance/BENCHMARK-RESULTS.md)
- **Diseño y Motor Universal (Missions 01–02):** [Design System](docs/design/DESIGN-SYSTEM.md) | [Universal Camera Engine](docs/architecture/UNIVERSAL-CAMERA-ENGINE.md) | [21 Familias de Cámaras](docs/DEVICE-COMPATIBILITY.md) | [Matriz de Compatibilidad](docs/COMPATIBILITY-MATRIX.md)
- **Auditorías:**
  - Mission 04: [Auditoría](docs/audit/MISSION-04-AUDIT.md) | [Pruebas QA (86/86)](docs/audit/MISSION-04-TEST-REPORT.md) | [Seguridad](docs/audit/MISSION-04-SECURITY-REPORT.md) | [Rendimiento](docs/audit/MISSION-04-PERFORMANCE.md)
  - Mission 03: [Auditoría](docs/audit/MISSION-03-AUDIT.md) | [Pruebas](docs/audit/MISSION-03-TEST-REPORT.md) | [Seguridad](docs/audit/MISSION-03-SECURITY-REPORT.md) | [Rendimiento](docs/audit/MISSION-03-PERFORMANCE.md)
  - Missions 00–02: [M02 Audit](docs/audit/MISSION-02-AUDIT.md) | [M01 Audit](docs/audit/MISSION-01-AUDIT.md) | [M00 Audit](docs/audit/MISSION-00-AUDIT.md)
- **Proyecto:** [Roadmap](docs/ROADMAP.md) | [Changelog](CHANGELOG.md) | [Seguridad](SECURITY.md)
