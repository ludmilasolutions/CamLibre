# CamLibre — Local NVR Benchmarks & Endurance Status (Fase Y — v1.4.0)

> **Transparencia obligatoria:** Todas las cifras de ejecución registradas corresponden a **JVM OpenJDK 21 + `SyntheticMp4MuxerSink` sobre Linux x86_64**. Las pruebas prolongadas en Android real (15 min, 30 min, 1 h, 4 h, 24 h), el consumo real de batería/temperatura y el rendimiento real de `MediaMuxer`/`SQLite` en flash eMMC/UFS permanecen **pendientes de validación física** (`ANDROID_RUNTIME_BLOCKED`).

## 1. Benchmarks medidos realmente en `./scripts/run-qa.sh`

| Escenario | Entorno | Medición real | Notas |
|---|---|---:|---|
| Ciclo NVR 1 cámara (inicio + 30 frames H.264 + finalización atómica + validación MP4 + índice) | JVM / Disco tmpfs | **10,2 ms** | 0 decodificadores de video usados |
| Ciclo NVR 2 cámaras simultáneas (30 frames c/u + finalización atómica) | JVM / Disco tmpfs | **11,1 ms** | Sesiones aisladas |
| Ciclo NVR 4 cámaras simultáneas (30 frames c/u + finalización atómica) | JVM / Disco tmpfs | **21,7 ms** | Escalado lineal |
| Consulta paginada del índice (`querySegments`, 500x) | JVM (InMemoryBackend) | **5,3 µs / op** | Listo para UI sin lag |
| Construcción de línea de tiempo diaria (`buildDayTimeline`, 500x) | JVM | **14,2 µs / op** | Incluye detección de huecos y marcadores |
| Fugas de threads tras NVR + lab + shutdown | JVM | **before=1, after=1 (delta=0)** | Pool `CamLibre-NvrDiskIO` cerrado limpiamente |

## 2. Evolución del tamaño del APK (bytes exactos)

| Versión | Misión | Tamaño APK (bytes) | Delta | Dependencias |
|---|---|---:|---:|---:|
| `v1.0.0` | Base | 66.708 | — | 0 |
| `v1.0.1` | Mission 00 | 91.490 | +24.782 | 0 |
| `v1.1.0` | Mission 01 | 136.546 | +45.056 | 0 |
| `v1.2.0` | Mission 02 | 240.804 | +104.258 | 0 |
| `v1.3.0` | Mission 03 | 281.840 | +41.036 | 0 |
| **`v1.4.0`** | **Mission 04 (Local NVR & Storage)** | **347.376** | **+65.536** | **0** |

El APK v1.4.0 ocupa **339,2 KiB** (< 34% del objetivo de 1 MiB) sin sacrificar integridad multimedia ni añadir dependencias de terceros.

## 3. Pruebas prolongadas (15m / 30m / 1h / 4h / 24h)

- **Estado:** **NO ejecutadas en hardware Android real** por ausencia de dispositivo conectado.
- **No** se declara estabilidad de 24 h ni se inventan porcentajes de batería o °C; el procedimiento completo para ejecutarlas en tu teléfono figura en [`docs/HARDWARE-VALIDATION.md`](../HARDWARE-VALIDATION.md).
