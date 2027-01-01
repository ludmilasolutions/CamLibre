# CamLibre — MISSION 03 Test Report (v1.3.0)

**Comando ejecutado:** `./scripts/run-qa.sh`  
**Resultado global:** **66 / 66 suites aprobadas (0 fallos, 0 advertencias `-Xlint:all`, 0 fugas de threads)**  

## 1. Distribución de niveles de verificación

| Nivel de certificación | Estado | Evidencia real |
|---|---|---|
| **1. Implementación en código** | Completado | 100% Android nativo Java, 0 dependencias externas |
| **2. Verificación automatizada (JVM + Device Lab loopback)** | **66 / 66 PASS** | `ProtocolUnitTests` (22) + `Mission01EngineTests` (16) + `Mission02UiUxTests` (12) + `Mission03MultiCamTests` (16) |
| **3. Validación Android Runtime (emulador/ADB)** | **`ANDROID_RUNTIME_BLOCKED`** | VM sin KVM/emulador ni dispositivo ADB conectado; script `scripts/android-runtime-validate.sh` listo |
| **4. Validación en cámara física (KEUB GXF-59 y otras)** | **Pendiente** | Kit 2.0 en `docs/HARDWARE-VALIDATION.md` + botón de exportación sanitizada en Ajustes |
| **5. Certificación de rendimiento multicámara real** | **Pendiente** | Benchmarks JVM/loopback registrados; métricas `MediaCodec`/batería/térmica físicas pendientes |

## 2. Regresión de misiones anteriores (50 / 50 PASS)

- **Mission 00 (`ProtocolUnitTests`):** **22 / 22 PASS** (AES-256-GCM, migración de perfiles, sanitización de URLs/diagnósticos, V380, RTSP Basic/Digest, RTP H.264/H.265, MJPEG, ONVIF, MP4 integrity, ADPCM, servidores mock).
- **Mission 01 (`Mission01EngineTests`):** **16 / 16 PASS** (ONVIF Device/Media/PTZ, WS-Security, XXE/DTD/depth, TLS estricto, RTSP H.265/G.711/IPv6, V380/MJPEG adapters, Registry 21 familias, Discovery, Onboarding, concurrencia y PTZ Stop).
- **Mission 02 (`Mission02UiUxTests`):** **12 / 12 PASS** (contraste WCAG 2.2 AA oscuro y claro, paridad completa EN/ES-AR incluyendo las nuevas claves de Mission 03, preferencias, organización, migración v1.2.0, PreviewCache, RecordingsRepository, gating de capacidades, taxonomía de errores, seguridad del Manifest).

## 3. Nuevas suites de Mission 03 (`Mission03MultiCamTests` — 16 / 16 PASS)

| # | Suite | Tiempo | Qué verifica |
|---|---|---:|---|
| 01 | `testDeviceProfilerClassification` | 7 ms | Clasificación `LIMITED`/`STANDARD`/`ADVANCED`/`HIGH_PERFORMANCE`, descenso térmico/ahorro y descuento conservador de decodificadores |
| 02 | `testResourceBudgetProfilesAndClamping` | 3 ms | Perfiles `AUTO`, `MAX_SAVINGS`, `BALANCED`, `HIGH_PERFORMANCE`, `CUSTOM` acotado al techo del hardware y penalización/recuperación ante fallo de decodificador |
| 03 | `testThermalEscalationAndHysteresis` | 0 ms | Escalamiento inmediato (0→4), tope 1 stream en `CRITICAL`, enfriamiento escalonado con cooldown de 15 s |
| 04 | `testDecoderPoolCapacityEvictionAndFailureGuard` | 1 ms | Límite de instancias, desalojo por prioridad protegiendo grabaciones y pausa automática tras 3 fallos consecutivos |
| 05 | `testSurfaceRegistryGenerationGuard` | 0 ms | Protección generacional frente a callbacks tardíos de `Surface` |
| 06 | `testSixTierStreamPriority` | 19 ms | Orden estricto de 6 niveles (Focus > PTZ > Recording > Visible Fav > Visible > Offscreen) |
| 07 | `testAdaptiveQualityHysteresisAndNoFakeSubstream` | 0 ms | Detección de sub-stream real (nunca inventado), histéresis de 10 s y congelamiento de calidad durante grabación |
| 08 | `testStreamSchedulerPolicies` | 262 ms | Inicio escalonado, backoff exponencial con jitter ±20%, cancelación inmediata y **0 reintentos** ante `AUTH_FAILED`/`CERTIFICATE_ERROR`/`FIRMWARE_UNSUPPORTED`/`CLOUD_DEPENDENT`/`UNAUTHORIZED_ENDPOINT` |
| 09 | `testConnectionHealthMonitor` | 3 ms | TTFF exacto, FPS, resolución y detección de stream congelado (>12 s) |
| 10 | `testSelectiveAudioManager` | 8 ms | Silencio por defecto, conmutación exclusiva de 1 fuente (nunca mezcla), limpieza al quitar cámara |
| 11 | `testMonitoringGroupRepository` | 4 ms | Sin grupos ficticios, CRUD, orden favoritos primero, reordenamiento, `pruneCameraId` y borrado no destructivo |
| 12 | `testMonitoringLayoutsGeometry` | 0 ms | Layouts `1, 2, 4, 6, 9, 16` en vertical y horizontal |
| 13 | `testMultiCamSlotPlanningAndNoFakeLive` | 7 ms | Planificación 1–16 slots por tier, `RESOURCE_LIMITED` en excedentes, cero falsos `LIVE` |
| 14 | `testMultiProtocolDeviceLabAndErrorIsolation` | 742 ms | Servidores simultáneos RTSP H.264/H.265 + V380 + MJPEG + ONVIF + fallo `401` aislado sin afectar cámaras sanas |
| 15 | `testMultiCamStressAndBenchmarks` | 637 ms | Benchmarks 1000x (2,2–9,0 µs/op), 10 ciclos abrir/cambiar/cerrar (357 ms), **thread delta = 0** |
| 16 | `testHardwareValidationReportSanitization` | 0 ms | Informe de validación hardware sanitizado sin contraseñas ni tokens |

## 4. Verificación de compilación, firma y metadatos (`aapt2` & `apksigner`)

- **Escaneo de secretos:** `0` claves privadas versionadas, `0` contraseñas hardcodeadas.
- **Guarda `--mode release` sin variables de entorno:** Rechaza correctamente el firmado.
- **`aapt2 dump badging`:** `package='com.camlibre.app'`, `versionCode='5'`, `versionName='1.3.0'`, `minSdkVersion='26'`, `targetSdkVersion='35'`, locales `'--_--' 'es'`, 5 permisos mínimos preservados.
- **`apksigner verify`:** V2 + V3 válidos en debug y release.
