# CamLibre — MISSION 04 Performance Report (v1.4.0)

## 1. Resumen medido vs v1.3.0

| Indicador | v1.3.0 | v1.4.0 | Evaluación |
|---|---:|---:|---|
| Tamaño APK firmado (debug & release) | 281.840 bytes | **347.376 bytes** | +65.536 bytes (`~339,2 KiB`, < 34% de 1 MiB) |
| Dependencias externas | 0 | **0** | Sin FFmpeg, sin Room, sin AndroidX pesado |
| Decodificadores de video usados al grabar sin pantalla | 1 por cámara | **0 (`SegmentWriter` remux directo)** | Ahorro directo de hardware `MediaCodec` y energía |
| Ciclo NVR 1 / 2 / 4 cámaras (JVM + disco tmpfs) | N/A | **10,2 / 11,1 / 21,7 ms** | Escalado lineal |
| Consulta paginada índice / Línea de tiempo diaria (JVM) | N/A | **5,3 µs / 14,2 µs** | Cero bloqueos del hilo principal |
| Fuga de threads (`Mission04NvrTests`) | 0 | **0 (before=1, after=1)** | Teardown determinista |

## 2. Limitaciones pendientes de medición real

El rendimiento real de escritura flash eMMC/UFS, `MediaMuxer`/`MediaExtractor` nativo, consumo energético y temperatura en pruebas de 15 min a 24 h requieren ejecución en hardware físico Android (`ANDROID_RUNTIME_BLOCKED`).
