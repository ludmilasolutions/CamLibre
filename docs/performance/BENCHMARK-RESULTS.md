# CamLibre — Performance Benchmark Results (v1.3.0 vs v1.2.0)

> **Separación obligatoria de niveles de medición:** Todas las métricas de ejecución registradas abajo corresponden exclusivamente a **JVM OpenJDK 21 + Simulaciones de red loopback (`127.0.0.1`) en Linux x86_64**. **NO** representan mediciones de decodificación hardware `MediaCodec`, GPU, batería ni temperatura en un teléfono Android físico (estado actual: `ANDROID_RUNTIME_BLOCKED`).

## 1. Entorno de medición real (reproducible)

- **SO:** Linux `6.18.65` x86_64 (Ubuntu 24.04)
- **CPU:** 4 vCPU Intel Xeon 8581C
- **RAM:** 15 GiB
- **JDK:** OpenJDK 21.0.13
- **Android Build Tools:** SDK 35 (`aapt2`, `d8`, `zipalign`, `apksigner` 35.0.0)
- **Comando reproducible:** `./scripts/run-qa.sh`

## 2. Evolución del tamaño del APK (medición exacta en bytes)

| Versión | Misión | Tamaño APK (bytes) | Delta vs anterior | Dependencias externas | Permisos Android |
|---|---|---:|---:|---:|---:|
| `v1.0.0` | Base | 66.708 | — | 0 | 4 |
| `v1.0.1` | Mission 00 (Seguridad/Estabilidad) | 91.490 | +24.782 | 0 | 5 |
| `v1.1.0` | Mission 01 (Universal Engine 2.0) | 136.546 | +45.056 | 0 | 5 |
| `v1.2.0` | Mission 02 (UI/UX & Design System) | 240.804 | +104.258 | 0 | 5 |
| **`v1.3.0`** | **Mission 03 (Multi-Cam & Smart Resources)** | **281.840** | **+41.036 (+17,0%)** | **0** | **5** |

El APK v1.3.0 pesa **275,2 KiB**, muy por debajo del objetivo de `< 1 MiB` (26,9% del límite).

## 3. Benchmarks JVM y Multi-Camera Device Lab (medidos en `run-qa.sh`)

| Escenario | Entorno | Resultado medido real | Notas |
|---|---|---:|---|
| Planificación de cuadrícula 1 cámara (1000x `computeTilePlans`) | JVM | **9,0 µs / op** | Incluye ranking 6 niveles + presupuesto + calidad |
| Planificación de cuadrícula 2 cámaras (1000x) | JVM | **3,5 µs / op** | Tras calentamiento JIT |
| Planificación de cuadrícula 4 cámaras (1000x) | JVM | **3,3 µs / op** | Sin bloqueos de hilo principal |
| Planificación de cuadrícula 6 cámaras (1000x) | JVM | **2,3 µs / op** | Cero asignaciones pesadas |
| Planificación de cuadrícula 9 cámaras (1000x) | JVM | **2,2 µs / op** | Determinista |
| Planificación de cuadrícula 16 posiciones (1000x) | JVM | **4,0 µs / op** | Sub-10 microsegundos incluso en 4x4 |
| Lab multiprotocolo simultáneo (RTSP H.264 + H.265 + V380 + MJPEG + ONVIF + fallo 401) | Loopback TCP | **742 ms total** | Aislamiento verificado: fallo 401 no afecta vecinos |
| Stress 10 ciclos abrir/cambiar layout/cerrar (4 streams MJPEG simulados) | Loopback TCP | **357 ms total** | ~35,7 ms por ciclo completo |
| Fugas de threads tras stress multicámara | JVM | **before=1, after=1 (delta=0)** | Cero workers huérfanos |
| Probes loopback (Mission 01 regresión) | Loopback TCP | ONVIF 15,67 ms \| RTSP 0,71 ms \| V380 0,58 ms \| MJPEG 0,50 ms | Sin regresiones |
| Ordenamiento/filtro UI 200x sobre 100 cámaras (Mission 02 regresión) | JVM | **10,23 ms** (Heap 12.051 KB, thread delta 0) | Sin regresiones |

## 4. Métricas pendientes de medición en Android físico (NO inventadas)

Las siguientes métricas **no pueden medirse** en este entorno sin hardware Android ni emulador KVM y permanecen registradas como **Pendientes de validación física**:
- Tiempo real de arranque en frío (`ActivityManager: Displayed`) en Android 8–15.
- Tiempo hasta el primer frame renderizado por `MediaCodec` hardware (1, 2, 4, 6, 9, 16 posiciones).
- Consumo real de RAM PSS (`dumpsys meminfo`), CPU (`top`), GPU (`gfxinfo`), batería (`batterystats`) y temperatura de SoC en pruebas prolongadas de 15, 30 y 60 minutos.
- Comportamiento real de `MediaMuxer` + `MediaStore` (`IS_PENDING`) bajo cambios de cuadrícula en Android 8–15.
