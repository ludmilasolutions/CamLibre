# CamLibre — Multi-Camera Device Lab (Fase P)

## 1. Propósito

Ampliar el laboratorio local, gratuito y reproducible de Mission 01 (`tests/lab/DeviceLabSimulators.java`) con escenarios multicámara simultáneos en `tests/Mission03MultiCamTests.java`, utilizando **exclusivamente servidores loopback (`127.0.0.1`) y datos sintéticos libres**. No se conectan cámaras públicas de terceros ni se utilizan grabaciones privadas.

## 2. Escenarios reproducibles verificados

| Escenario | Implementación en `tests/Mission03MultiCamTests.java` | Qué valida |
|---|---|---|
| Cuadrículas 1, 2, 4, 6, 9 y 16 posiciones | `testMultiCamSlotPlanningAndNoFakeLive` | Aplicación de presupuestos `LIMITED`/`STANDARD`/`ADVANCED`/`HIGH_PERFORMANCE`, priorización de favoritos, estado `RESOURCE_LIMITED` para excedentes y ausencia total de falsos `LIVE`. |
| Multiprotocolo simultáneo (RTSP H.264 + RTSP H.265 + V380 + MJPEG + ONVIF) | `testMultiProtocolDeviceLabAndErrorIsolation` | Operación concurrente de adaptadores heterogéneos con sus propios sockets y máquinas de estado. |
| Aislamiento ante credenciales incorrectas (`401 Unauthorized`) | `testMultiProtocolDeviceLabAndErrorIsolation` | La cámara con `MockRtspServer.Mode.AUTH_401` entra en `AUTH_ERROR` sin reintentos automáticos, mientras las otras 4 cámaras continúan operando normalmente. |
| Fallos de decodificador y guardia anti-bucle | `testDecoderPoolCapacityEvictionAndFailureGuard` | Desalojo respetuoso con grabaciones activas y pausa controlada tras 3 fallos consecutivos. |
| Presión térmica, baja memoria y ahorro de energía | `testThermalEscalationAndHysteresis`, `testDeviceProfilerClassification` | Escalamiento inmediato (0→4), recorte a 1 stream en `CRITICAL`, y recuperación escalonada con histéresis de 15 s. |
| Certificados inválidos, endpoints no autorizados, firmware cifrado | `testStreamSchedulerPolicies` + suites Mission 01 | Bloqueo inmediato sin reintento automático ni fallback silencioso. |
| Reconexiones con backoff + jitter ±20% y cancelación inmediata | `testStreamSchedulerPolicies` | Prevención de tormentas de reconexión y cancelación limpia sin ejecución tardía. |
| Stress de 10 ciclos abrir/cambiar layout/cerrar | `testMultiCamStressAndBenchmarks` | Estabilidad ante cambios rápidos de cuadrícula con `0` fugas de threads (`before=1, after=1`). |

## 3. Diferencia explícita frente a hardware Android real

> **Advertencia técnica obligatoria:** Validar 16 posiciones planificadas y múltiples servidores simulados en JVM/loopback demuestra corrección de concurrencia, aislamiento de protocolos, planificación de prioridades, límites de memoria y cancelación determinista. **NO equivale** a decodificar 16 streams de video simultáneos mediante `MediaCodec` hardware en un teléfono Android real, donde la capacidad efectiva depende del chipset, memoria gráfica y disipación térmica del dispositivo físico.
