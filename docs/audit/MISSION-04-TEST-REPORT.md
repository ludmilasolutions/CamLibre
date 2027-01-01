# CamLibre — MISSION 04 Test Report (v1.4.0)

**Comando ejecutado:** `./scripts/run-qa.sh`  
**Resultado global:** **86 / 86 suites aprobadas (0 fallos, 0 advertencias `-Xlint:all`, 0 fugas de threads)**  

## 1. Regresión completa de misiones anteriores (66 / 66 PASS)

- **Mission 00 (`ProtocolUnitTests`):** **22 / 22 PASS**
- **Mission 01 (`Mission01EngineTests`):** **16 / 16 PASS**
- **Mission 02 (`Mission02UiUxTests`):** **12 / 12 PASS** (contraste WCAG 2.2 AA + paridad 100% EN/ES-AR incluyendo las nuevas claves Mission 04)
- **Mission 03 (`Mission03MultiCamTests`):** **16 / 16 PASS**

## 2. Nuevas suites de Mission 04 (`Mission04NvrTests` — 20 / 20 PASS)

| # | Suite | Tiempo | Qué verifica |
|---|---|---:|---|
| 01 | `testRecordingStateMachine` | 1 ms | 11 estados atómicos, idempotencia, estado terminal `DELETED`, protección contra borrado automático |
| 02 | `testRecordingPolicyEngine` | 8 ms | Modos por cámara (continua OFF y audio OFF por defecto), cero duplicados, parada térmica/usuario |
| 03 | `testRecordingScheduler` | 67 ms | Cruce de medianoche `22:00→06:00` en `America/Argentina/Buenos_Aires`, precondiciones y detección de solapamientos |
| 04 | `testSegmentWriterDirectRemuxAndPtsGuard` | 6 ms | Remux directo H.264/H.265 sin decodificador, espera keyframe, guardia PTS monotónico y rotación por duración |
| 05 | `testSegmentWriterFormatChangesAndAudioHonesty` | 0 ms | Rotación por cambio de resolución/codec, clasificación honesta AAC vs G.711 y rechazo de MJPEG directo |
| 06 | `testAtomicFinalizerFaultInjectionAllStages` | 22 ms | Inyección de `IOException` en `CLOSE_CONTAINER`, `VALIDATE_MP4`, `PUBLISH_FILE` y `UPDATE_INDEX` (0 borrados prematuros) |
| 07 | `testRecoveryManager` | 14 ms | Clasificación `RECOVERABLE`/`PARTIALLY_RECOVERABLE`/`CORRUPT`, recuperación por copia y borrado solo autorizado |
| 08 | `testIndexRepositoryPaginationAndReconciliation` | 5 ms | Paginación, neutralización SQL injection, deduplicación de rutas y marcado `UNAVAILABLE` |
| 09 | `testTimelineEngine` | 4 ms | Bloques día/hora/minuto, huecos `INTERRUPTION_GAP`, salto temporal y alineación 4 cámaras |
| 10 | `testPlaybackEngine` | 4 ms | Velocidades 0,5×–4× por API, salto de corruptos/huecos y fallback secuencial en hardware limitado |
| 11 | `testStorageBudgetAndPathSecurity` | 0 ms | Clamping al espacio real, bloqueo de `../` path traversal y validación de URIs locales |
| 12 | `testStorageForecastEngine` | 7 ms | Distinción `UNAVAILABLE` vs `ESTIMATED` vs `MEASURED` con margen conservador +15% |
| 13 | `testRetentionPolicyManager` | 3 ms | Opt-in explícito, FIFO vencidos/límite, inmunidad de protegidos/activos/archivos externos |
| 14 | `testProtectedRecordingsAndBookmarks` | 1 ms | Confirmación reforzada para borrar protegidos, contabilidad de bytes y búsqueda de marcadores |
| 15 | `testExportManagerAndCancellation` | 8 ms | Copia sin pérdida verificada, cancelación inmediata sin tocar original, rechazo de `../` |
| 16 | `testSmartResourceManager20` | 0 ms | Prioridad de 8 niveles (`SAFE_FINALIZATION` #1) y presupuestos NVR de disco/exportación/reproducción |
| 17 | `testLocalNvrEngineEndToEnd` | 40 ms | Grabación simultánea, aislamiento ante fallo simulado `ENOSPC` y reporte Kit 3.0 sanitizado |
| 18 | `testMission05Contracts` | 0 ms | `NoOpFrameAnalysisProvider` emite 0 eventos ficticios y `supportsBiometricIdentification() == false` |
| 19 | `testManifestAndSecurityHardening` | 2 ms | Sin `MANAGE_EXTERNAL_STORAGE`, `dataSync`, `PlaybackActivity`/`Service`/`FileProvider` no exportados |
| 20 | `testNvrBenchmarksAndThreadSafety` | 154 ms | Benchmarks 1/2/4 cámaras (10,2–21,7 ms), query 5,3 µs, timeline 14,2 µs, **thread delta = 0** |
