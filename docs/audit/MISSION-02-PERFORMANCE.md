# CamLibre — Mission 02 Performance & Resource Report (Fase O)

**Versión medida:** `v1.2.0` (`versionCode=4`)  
**Objetivo de tamaño APK:** `< 1 MiB (1,048,576 bytes)` — **CUMPLIDO CON AMPLIO MARGEN (`240,804 bytes` = `0.23 MiB`, 4.4× menor al tope)**.

---

## 1. Evolución exacta de tamaño del APK

| Versión | Misión | Tamaño exacto (bytes) | Tamaño (KB) | Delta vs versión anterior |
|---|---|---|---|---|
| `v1.0.0` | Inicial | `66,708` | `65.1 KB` | — |
| `v1.0.1` | Mission 00 (Seguridad & Estabilidad) | `91,490` | `89.3 KB` | `+24,782 bytes` |
| `v1.1.0` | Mission 01 (Universal Camera Engine 2.0) | `136,546` | `133.3 KB` | `+45,056 bytes` |
| **`v1.2.0`** | **Mission 02 (Design System + UI/UX + i18n)** | **`240,804`** | **`235.2 KB`** | **`+104,258 bytes`** |

> Todo el Design System 1.0 (Dark + Light), Adaptive + Monochrome Icon, Splash Screen, 19 iconos vectoriales, localización completa EN + ES-AR, shell de 3 pestañas, Asistente de 6 pasos, Reproductor con zoom/pan digital y PTZ, Grabaciones y Centro de Ajustes con App Lock suman solo **104 KB** sin ninguna librería externa pesada.

---

## 2. Métricas reales medidas en JVM & Device Lab

Medido en Ubuntu 24.04 Linux, OpenJDK `21.0.13`:

| Métrica | Valor real medido | Referencia |
|---|---|---|
| **200× filtrado + ordenamiento sobre 100 cámaras (`CameraOrganizer`)** | **`10.90 ms`** (`0.055 ms/op`) | Sin impacto perceptible en hilo UI |
| **50× ciclos de escritura/limpieza de caché de miniaturas (`PreviewCacheManager`)** | **`10.14 ms`** (`0.20 ms/op`) | Escritura atómica `.tmp -> rename` |
| **ONVIF full probe (8 llamadas SOAP + XML seguro)** | **`17.71 ms`** | Estable vs v1.1.0 (`15.81 ms`) |
| **RTSP / V380 / MJPEG loopback probes** | **`1.33 ms` / `1.54 ms` / `0.79 ms`** | Sin regresión multimedia |
| **Decodificación G.711 A-law (10 s = 80,000 muestras)** | **`2.40 ms`** | ~4,166× tiempo real |
| **Heap JVM en suite UI/Storage** | **`12,051 KB`** (~11.8 MB) | Muy bajo consumo |
| **Delta de hilos activos tras todas las pruebas** | **`0` hilos** (`delta=0`) | Cero fugas de threads |

---

## 3. Protecciones de recursos UI verificadas en código

- **Cero streams activos en segundo plano en *Mis Cámaras*:** Las tarjetas usan únicamente miniaturas locales acotadas en `PreviewCacheManager` (LRU máx. 12 en RAM, `RGB_565`, máx. `256 KB`/imagen y `16 MB` en disco).
- **Cancelación determinista:** `MainActivity.onDestroy()` cierra `snapshotExecutor` y `RecordingsSectionController.shutdown()`; `OnboardingActivity.onStop()` cancela `discoveryManager`; `StreamActivity.onStop()` envía `PTZ:Stop`, exporta grabación activa y cierra la `CameraSession`.
- **Métricas pendientes de dispositivo real:** Arranque en frío Android, tiempo hasta primer frame `MediaCodec` físico, uso GPU/FPS de scroll y consumo de batería/RAM PSS (`dumpsys meminfo`) quedan pendientes de hardware físico (ver `docs/HARDWARE-VALIDATION.md`).
