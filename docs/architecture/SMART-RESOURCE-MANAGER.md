# CamLibre — Smart Resource Manager 2.0 (v1.4.0)

## 1. Evolución de 1.0 (Mission 03) a 2.0 (Mission 04)

Smart Resource Manager 2.0 amplía la gestión de recursos multicámara (`DeviceCapabilityProfiler`, `ResourceBudgetManager`, `ThermalProtectionManager`) incorporando presupuestos y prioridades específicas para el **Local NVR Engine 1.0**.

## 2. Jerarquía de prioridades de 8 niveles (`ResourceBudgetManager.TaskPriority`)

| Prioridad | Peso | Tarea |
|---|---:|---|
| 1 | `1000` | `SAFE_FINALIZATION` — Finalización atómica segura de grabaciones (integridad de datos primero) |
| 2 | `900` | `ACTIVE_MANUAL_RECORDING` — Grabaciones manuales iniciadas por el usuario |
| 3 | `800` | `AUTHORIZED_AUTO_RECORDING` — Grabaciones continuas o programadas autorizadas |
| 4 | `700` | `SELECTED_LIVE_CAMERA` — Cámara seleccionada en vivo / Focus Mode |
| 5 | `600` | `SELECTED_HISTORICAL_PLAYBACK` — Reproducción histórica seleccionada |
| 6 | `400` | `VISIBLE_GRID_CAMERA` — Otras cámaras visibles en la cuadrícula |
| 7 | `250` | `NON_URGENT_EXPORT` — Exportaciones locales de clips |
| 8 | `100` | `THUMBNAIL_OR_MAINTENANCE` — Generación de miniaturas y tareas secundarias |

## 3. Presupuestos NVR en `ResourceBudget`

Además de `maxActiveStreams`, `maxHardwareDecoders`, `maxConcurrentConnects` y `maxMemoryBudgetMb`, v2.0 calcula dinámicamente:
- `maxActiveRecordings` y `maxOpenSegments` (acotados bajo estrés térmico/memoria).
- `maxConcurrentExports` (acotado a `1` para evitar saturación de I/O flash).
- `maxHistoricalPlaybacks` (`1..4` según decodificadores hardware reales; fallback secuencial en gama baja).
- `maxDiskWriteMbps` (presupuesto conservador de escritura en almacenamiento interno).
- **Grabación sin decodificador:** `SegmentWriter` remultiplexa directo a MP4 sin ocupar un decodificador `MediaCodec` cuando la cámara no se está renderizando en pantalla.

## 4. Perfiles operativos y políticas térmicas/batería

Preserva los 5 perfiles (`AUTO`, `MAX_SAVINGS`, `BALANCED`, `HIGH_PERFORMANCE`, `CUSTOM` acotado al techo del hardware), clasificación dinámica (`LIMITED`, `STANDARD`, `ADVANCED`, `HIGH_PERFORMANCE`), protección térmica de 5 niveles (`ThermalProtectionManager`, cooldown 15 s) y añade políticas por cámara en `RecordingPolicyEngine`: `CHARGING_ONLY` / `ALLOW_BATTERY`, `minBatteryPercent`, `pauseOnHighThermal` y `wifiOnly`.
