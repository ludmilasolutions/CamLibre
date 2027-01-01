# CamLibre — Smart Recording Timeline (Fase K)

## 1. Modelo de datos (`RecordingTimelineEngine`)

- **Niveles de zoom:** `DAY` (24 h), `HOUR` (60 min) y `MINUTE` (10 min).
- **Diferenciación visual honesta (`BlockType`):**
  - `RECORDING_MANUAL`
  - `RECORDING_CONTINUOUS`
  - `RECORDING_SCHEDULED`
  - `RECORDING_PROTECTED`
  - `INTERRUPTION_GAP` (huecos ≥ 3 s entre segmentos consecutivos — nunca oculta cortes)
  - `UNAVAILABLE_FILE` (archivos faltantes o corruptos)
- **Resolución temporal (`resolveAtTimestamp`):** al tocar una hora exacta dentro de un segmento, calcula el offset milisegundo exacto; si cae en un hueco sin grabación, salta honestamente al siguiente segmento disponible con aviso claro.
- **Cero eventos ficticios:** solo muestra segmentos reales, interrupciones reales y marcadores locales del usuario. Preparado para eventos locales reales en Mission 05 (`Mission05Contracts`).
- **Alineación multicámara (`alignMultiCameraReference`):** alinea hasta 4 cámaras en una marca de tiempo común informando disponibilidad por cámara sin afirmar sincronización exacta cuadro a cuadro.
