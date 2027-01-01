# CamLibre — Adaptive Stream Quality & Priority Policy

## 1. Ranking determinista de 6 niveles (`StreamPriorityManager`)

Cuando el número de cámaras en una cuadrícula supera el presupuesto de streams activos (`ResourceBudget.maxActiveStreams`), `StreamPriorityManager` asigna prioridad en este orden estricto:

1. **Cámara enfocada en pantalla completa (`PRIORITY_FOCUSED = 1000`).**
2. **Cámara con interacción PTZ activa (`PRIORITY_PTZ = 900`).**
3. **Cámara con grabación manual iniciada por el usuario (`PRIORITY_RECORDING = 850`).**
4. **Cámara favorita visible en cuadrícula (`PRIORITY_VISIBLE_FAVORITE = 600`).**
5. **Otras cámaras visibles en cuadrícula (`PRIORITY_VISIBLE = 400`).**
6. **Cámaras fuera de pantalla (`PRIORITY_OFFSCREEN = 100`).**

El desempate determinista preserva el orden del usuario en el grupo (`slotIndex`).

## 2. Selección adaptativa de calidad (`AdaptiveQualityController`)

### Reglas fundamentales

1. **Nunca inventar sub-streams:** `hasRealSecondaryStream(CameraProfile)` únicamente devuelve `true` si la cámara cuenta con una `secondaryStreamUrl` verificada (ONVIF/RTSP) o soporta cambio nativo de canal SD/HD documentado (V380). Si una cámara RTSP solo expone un stream principal, CamLibre permanece en `MAIN` y, bajo presión de recursos, reduce la cantidad de streams simultáneos en lugar de fingir un stream secundario.
2. **Sin transcodificación pesada en el teléfono:** Reducir el tamaño de renderizado en pantalla no reduce el bitrate ni la decodificación; por eso CamLibre cambia la pista real de origen cuando la cámara la ofrece.
3. **Histéresis de 10 segundos (`HYSTERESIS_COOLDOWN_MS = 10_000 ms`):** Una vez aplicada una decisión de calidad, los cambios no urgentes esperan al menos 10 s para evitar oscilaciones continuas ("ping-pong" HD↔SD).
4. **Protección de grabaciones activas:** Si `recordingActive == true`, `decideQuality(...)` congela la calidad vigente para no reiniciar el `MediaMuxer` ni corromper el contenedor MP4.
5. **Degradación antes de desconexión:** Ante presión térmica (`thermalSeverity >= 2`) o cuadrícula múltiple con `preferSecondaryInGrid == true`, primero baja a `SECONDARY` (cuando existe) antes de limitar cámaras a `RESOURCE_LIMITED`.
