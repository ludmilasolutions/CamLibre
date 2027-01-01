# CamLibre — Smart Resource Manager 1.0

## 1. Objetivo

Determinar de forma conservadora y dinámica cuántas cámaras pueden decodificarse simultáneamente en cada dispositivo Android (gama baja, media, avanzada o tablet) sin provocar `OutOfMemoryError`, saturación de `MediaCodec`, ANR ni sobrecalentamiento.

## 2. Componentes (`com.camlibre.app.resources`)

### 2.1 `DeviceCapabilityProfiler`

Recolecta métricas reales mediante APIs oficiales de Android (sin permisos invasivos):
- `ActivityManager.MemoryInfo`: RAM total, RAM disponible, `memoryClass`, bandera `lowMemory`.
- `Runtime.getRuntime().availableProcessors()`: cantidad de núcleos CPU.
- `MediaCodecList(REGULAR_CODECS)`: presencia de decodificadores **hardware** (excluyendo `OMX.google.*` y `c2.android.*`) para `video/avc` (H.264) y `video/hevc` (H.265), `getMaxSupportedInstances()` (API 23+) y resolución máxima declarada.
- `PowerManager`: estado térmico (`getCurrentThermalStatus()` API 29+) y modo ahorro de energía (`isPowerSaveMode()`).
- `BatteryManager`: nivel de batería y estado de carga.
- `ConnectivityManager`: red local sin medición (`NET_CAPABILITY_NOT_METERED`).
- `Configuration`: dimensiones de pantalla (`screenWidthDp × screenHeightDp`).

**Descuento conservador de decodificadores (`computeConservativeHardwareDecoderCap()`):**
Nunca se asume que `MediaCodec.getMaxSupportedInstances()` garantice ese número de streams reales simultáneos. CamLibre aplica un factor conservador (~55% de las instancias declaradas, acotado a un máximo absoluto de 12 decodificadores simultáneos antes de validación física) y penaliza inmediatamente ante presión térmica o de memoria.

### 2.2 Clasificación dinámica (`PerformanceTier`)

| Categoría | Objetivo orientativo (no garantía) | Criterios combinados (multi-factor) |
|---|---|---|
| `LIMITED` | Priorizar 1 stream activo | RAM < 2.2 GB, RAM libre < 450 MB, `lowMemory`, < 4 núcleos o sin H.264 HW. |
| `STANDARD` | Evaluar 2–4 streams activos | RAM ≥ 3.5 GB, H.264 HW, ≥ 2 decodificadores conservadores. |
| `ADVANCED` | Evaluar 4–9 streams activos | RAM ≥ 5.5 GB, H.264+H.265 HW, ≥ 4 decodificadores conservadores, ≥ 6 núcleos. |
| `HIGH_PERFORMANCE` | Evaluar hasta 16 posiciones (límite conservador real acotado por hardware) | RAM ≥ 7.5 GB, `memoryClass` ≥ 256 MB, ≥ 8 núcleos, ≥ 8 decodificadores conservadores. |

En estado térmico `SEVERE` o modo ahorro de energía, la clasificación desciende automáticamente un nivel.

### 2.3 Perfiles operativos (`ResourceBudgetManager.OperatingProfile`)

1. **`AUTO` (Predeterminado):** Ajusta streams activos, decodificadores, concurrencia y uso de sub-streams según la clasificación real y el estado térmico/memoria.
2. **`MAX_SAVINGS` (Ahorro máximo):** 1 cámara activa máxima, preferencia estricta por sub-streams, refresco de snapshots cada 30 s, MJPEG limitado a 5 fps.
3. **`BALANCED` (Equilibrado):** Balance entre fluidez y batería; prioriza cámaras visibles y sub-streams reales (máx. 4 en dispositivos estándar/avanzados).
4. **`HIGH_PERFORMANCE` (Alto rendimiento):** Aprovecha hasta el techo seguro del dispositivo manteniendo intactas las protecciones térmicas y de memoria.
5. **`CUSTOM` (Personalizado):** Permite elegir máximo de streams (1/2/4/6/9/16), preferencia de sub-streams e intervalo de snapshots, **siempre acotado por el techo crítico del dispositivo** (`hardDeviceCap`) para impedir configuraciones peligrosas.

### 2.4 `ThermalProtectionManager`

Respuesta progresiva en 5 niveles (`NORMAL` → `LIGHT` → `MODERATE` → `SEVERE` → `CRITICAL`):
- **Escalamiento inmediato** ante aumento térmico, `lowMemory`, batería ≤ 12–20% sin carga o paso a segundo plano.
- **Recuperación gradual con histéresis (`RECOVERY_COOLDOWN_MS = 15 s`):** desciende un solo nivel por ventana de enfriamiento para evitar oscilaciones.
- **Nunca** desactiva protecciones térmicas del sistema ni mantiene `WakeLock` indefinidos.
