# CamLibre — Mission 01 Performance & Resource Baseline (Fase M)

**Versión medida:** `v1.1.0` (`versionCode=3`)  
**Línea base comparativa:** `v1.0.0` (`66,708 bytes`) y `v1.0.1` (`91,490 bytes`)  
**Política de honestidad:** Únicamente se reportan métricas **realmente medidas** en el entorno disponible (Linux JVM + Device Lab loopback + tamaño real de APK). Las métricas dependientes de hardware móvil real (batería, temperatura, primer frame en `MediaCodec` físico y latencia Wi-Fi) se declaran explícitamente como **pendientes de medición física**.

---

## 1. Comparativa exacta de tamaño del APK

| Versión | Artefacto | Tamaño exacto (bytes) | Tamaño (KB) | Delta vs versión anterior |
|---|---|---|---|---|
| `v1.0.0` | `CamLibre-v1.0.apk` | `66,708` | `65.1 KB` | — |
| `v1.0.1` | `CamLibre-v1.0.1-debug.apk` / `release.apk` | `91,490` | `89.3 KB` | `+24,782 bytes` (`+37.2%`) |
| **`v1.1.0`** | `CamLibre-v1.1.0-debug.apk` | **`136,546`** | **`133.3 KB`** | **`+45,056 bytes` (`+49.2%`)** |
| **`v1.1.0`** | `CamLibre-v1.1.0-release.apk` | **`136,546`** | **`133.3 KB`** | **`+45,056 bytes` (`+49.2%`)** |

> El incremento de `45 KB` incorpora la arquitectura completa Universal Camera Engine 2.0 (13 clases), ONVIF Engine 1.0 (SOAP/WS-Security/PTZ/XXE), RTSPS + IPv6 + G.711, adaptadores V380/MJPEG, registro de 21 familias, Smart Discovery y Smart Onboarding — manteniéndose por debajo de **140 KB totales** con cero dependencias pesadas.

---

## 2. Métricas reales medidas en el Device Lab (`testMeasurablePerformanceBaseline`)

Medición ejecutada en Ubuntu 24.04, OpenJDK `21.0.13`, loopback `127.0.0.1`:

| Métrica | Valor real medido | Observación |
|---|---|---|
| **ONVIF full probe** (`DateTime` + `DeviceInfo` + `Services` + `Profiles` + `StreamUri` + `SnapshotUri` + `Presets`) | **`15.81 ms`** | 8 intercambios SOAP completos con validación XML segura y WS-Security. |
| **RTSP probe** (`OPTIONS` + `DESCRIBE` + parseo SDP multi-pista) | **`0.74 ms`** | Conexión TCP + análisis de video/audio acotado. |
| **V380 probe** (Handshake Etapa 1 TCP `1167 -> 1168` + doble AES) | **`0.46 ms`** | Incluye cifrado doble AES-128 y lectura de `hasPtz`. |
| **HTTP/MJPEG probe** (HTTP GET + validación `Content-Type`) | **`0.44 ms`** | Validación de stream sin descargar frames ilimitados. |
| **Decodificación G.711 A-law (10 s de audio = 80,000 muestras)** | **`2.65 ms`** | Equivalente a **~3,773x tiempo real** (CPU marginal < 0.03%). |
| **Memoria Heap JVM utilizada durante suite completa** | **`19,315 KB`** (~18.9 MB) | Incluye todos los simuladores activos simultáneamente. |
| **Delta de hilos activos tras ciclo multi-sesión + simuladores** | **`0` hilos** (`before=1`, `after=1`) | Cero workers huérfanos verificados. |

---

## 3. Controles anti-regresión de recursos verificados en código

- **Sin busy loops ni polling agresivo:** Todos los sockets usan lecturas bloqueantes con `setSoTimeout` acotado; reconexiones usan backoff exponencial (`CameraConnectionManager` / `RtspClient` / `V380Client` / `MjpegClient`).
- **Sin buffers ilimitados:** `MAX_XML_BYTES = 512 KB`, `MAX_SDP_BYTES = 128 KB`, `MAX_FU_FRAME_BYTES = 4 MB`, `MAX_FRAME_BYTES = 4 MB` (MJPEG), `MAX_PACKET_BYTES = 16 KB` (G.711), `MAX_SUBNET_HOSTS = 510`.
- **Sin bloqueos del hilo principal Android:** Todo descubrimiento, sondeo (`SmartOnboardingController.testAndEnrichAsync`), red y decodificación corren fuera del `MainLooper`.
- **Liberación determinista de recursos:** `CameraSession.close()` detiene `StreamHandle` (incluyendo `PTZ:Stop`), libera `MediaPipeline` (`HardwareVideoDecoder`, `AdpcmAudioPlayer`, `G711AudioPlayer`, bitmaps) y cierra sockets.

---

## 4. Métricas pendientes de medición en hardware físico

Las siguientes métricas requieren un smartphone Android real y una cámara física en Wi-Fi (ver protocolo de registro en [`docs/HARDWARE-VALIDATION.md`](../HARDWARE-VALIDATION.md)):
- Tiempo hasta el primer frame renderizado (`MediaCodec` hardware real).
- Latencia punta-a-punta vidrio-a-vidrio en Wi-Fi 2.4 GHz / 5 GHz.
- Consumo de RAM PSS Android (`dumpsys meminfo com.camlibre.app`).
- Consumo de CPU y batería en sesión continua de 30 minutos.
- Temperatura del dispositivo durante decodificación H.264/H.265 prolongada.
