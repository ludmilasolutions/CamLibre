# CamLibre — Device Capability Profiling & Classification (v1.3.0)

## 1. Enfoque de perfilado

CamLibre **no** clasifica dispositivos mediante listas rígidas de marcas o modelos ni confía ciegamente en `MediaCodec.getMaxSupportedInstances()`. En su lugar, `DeviceCapabilityProfiler` combina múltiples señales reales del dispositivo mediante APIs oficiales de Android:

| Señal | API Android oficial | Uso en la clasificación |
|---|---|---|
| RAM total y disponible | `ActivityManager.getMemoryInfo` | Detecta memoria insuficiente (< 2.2 GB total o < 450 MB libre → `LIMITED`). |
| `memoryClass` y `lowMemory` | `ActivityManager.getMemoryClass` | Fuerza `LIMITED` inmediato si `lowMemory == true`. |
| Núcleos CPU | `Runtime.availableProcessors()` | Pondera concurrencia de red/parseo RTP (< 4 núcleos → `LIMITED`). |
| Decodificadores HW H.264/H.265 | `MediaCodecList(REGULAR_CODECS)` | Filtra decodificadores software (`OMX.google.*`, `c2.android.*`), calcula tope conservador (~55% de instancias declaradas, máx. 12). |
| Estado térmico | `PowerManager.getCurrentThermalStatus()` (API 29+) | `thermalStatus >= 3` degrada automáticamente un nivel; `ThermalProtectionManager` reduce streams activos progresivamente hasta 1. |
| Batería y ahorro de energía | `BatteryManager`, `PowerManager.isPowerSaveMode()` | `powerSaveMode` degrada un nivel y reduce refresco de vistas previas. |
| Red local sin medición | `ConnectivityManager.getNetworkCapabilities` | Informa si la conexión es WiFi/LAN local no medida. |
| Pantalla | `Configuration.screenWidthDp/HeightDp` | Adapta densidad de cuadrícula entre teléfonos compactos y tablets. |

## 2. Tabla de categorías orientativas (no garantías fijas)

| Categoría | Streams activos evaluados inicialmente | Perfil `AUTO` por defecto | Descenso dinámico en ejecución |
|---|---|---|---|
| `LIMITED` | 1 | 1 stream activo, sub-stream preferido, 1 decodificador | Se mantiene en 1 con fallback a vista previa si falla el decodificador. |
| `STANDARD` | 2–4 (acotado por `conservativeDecoders`) | Sub-streams en cuadrícula, máx. 1 grabación simultánea | Cae 1 stream por cada `recordDecoderFailure()` o alerta térmica. |
| `ADVANCED` | 4–9 (acotado por `conservativeDecoders`) | Sub-streams en cuadrícula, máx. 2 grabaciones simultáneas | Cae progresivamente ante presión de RAM/temperatura. |
| `HIGH_PERFORMANCE` | Hasta 16 posiciones (cap conservador real ≤ 12 decodificadores) | Sub-streams en cuadrícula, máx. 2 grabaciones simultáneas | Cae progresivamente y se recupera de a 1 paso tras enfriamiento (15 s). |

## 3. Aclaración honesta

Esta clasificación es una **política orientativa conservadora** basada en las capacidades declaradas y medidas localmente en el teléfono. **No** constituye un benchmark universal certificado de hardware OEM; cada dispositivo debe validarse físicamente mediante el Hardware Validation Kit 2.0 (`docs/HARDWARE-VALIDATION.md`).
