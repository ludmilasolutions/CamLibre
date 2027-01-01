# CamLibre — MISSION 03 Performance & Resource Management Report (v1.3.0)

## 1. Resumen comparativo v1.2.0 → v1.3.0

| Indicador | v1.2.0 | v1.3.0 | Delta / Evaluación |
|---|---:|---:|---|
| Tamaño APK firmado (debug & release) | 240.804 bytes | **281.840 bytes** | +41.036 bytes (+17,0%, < 276 KiB; meta < 1 MiB ampliamente cumplida) |
| Dependencias externas | 0 | **0** | Sin incremento de DEX de terceros |
| Permisos Android | 5 | **5** | Sin impacto adicional de sistema |
| Planificación de cuadrícula 16 posiciones (JVM) | N/A | **4,0 µs / op** | No bloquea el hilo principal UI |
| 10 ciclos abrir/cambiar/cerrar 4 streams (Loopback) | N/A | **357 ms** | Teardown rápido y determinista |
| Fuga de threads tras stress multicámara | 0 | **0 (before=1, after=1)** | `StreamScheduler` y sesiones cerrados limpiamente |

## 2. Salvaguardas anti-degradación implementadas

- **Sin busy loops ni polling agresivo:** `StreamScheduler` usa `ScheduledThreadPoolExecutor` con 2 hilos daemon y espera pasiva.
- **Sin tormentas de reconexión:** Inicio escalonado (180 ms/slot) + backoff exponencial (1,5 s → 30 s) con jitter ±20% + tope de 6 intentos + bloqueo inmediato en errores de autenticación/TLS.
- **Sin saturación de `MediaCodec`:** `DecoderPool` acota instancias por debajo del máximo declarado y detiene bucles tras 3 fallos consecutivos.
- **Sin trabajo innecesario en segundo plano:** `MainActivity.onStop()` y cambio de pestaña llaman inmediatamente a `monitoringController.pauseMonitoring()`.
- **Protección térmica y de batería:** `ThermalProtectionManager` reduce progresivamente carga (niveles 0→4) y recupera de a 1 paso cada 15 s.

## 3. Pendiente de certificación en hardware real

Las métricas reales de `MediaCodec` (FPS decodificados por hardware en 1/2/4/6/9/16 tiles), RAM PSS (`dumpsys meminfo`), temperatura de SoC y batería durante 15/30/60 minutos deben medirse en teléfonos Android físicos siguiendo `docs/HARDWARE-VALIDATION.md` y `scripts/android-runtime-validate.sh`.
