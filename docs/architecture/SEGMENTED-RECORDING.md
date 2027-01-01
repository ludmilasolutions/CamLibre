# CamLibre — Smart Segmented Recording (Fase G)

## 1. Motivación

Grabar horas continuas en un único archivo MP4 monolítico conlleva alto riesgo de pérdida total ante una desconexión de Wi-Fi, agotamiento de batería o cierre del proceso Android. CamLibre divide las grabaciones en segmentos independientes y verificables.

## 2. Duraciones configurables

`CameraRecordingPolicy.sanitizeSegmentMinutes(...)` admite:
- **1 minuto**
- **5 minutos (valor predeterminado)**
- **10 minutos**
- **15 minutos**
- **30 minutos**
- **60 minutos**

## 3. Rotación alineada a keyframes y metadatos

- Cuando el segmento alcanza la duración objetivo, `SegmentWriter` espera el siguiente **IDR keyframe** para cerrar atómicamente el segmento actual (`SEGMENT_ROTATED`) e iniciar el nuevo segmento comenzando con ese mismo keyframe (evitando artefactos de decodificación al inicio).
- Si cambia la resolución (`SPS`/`VPS`) o el codec (`H.264 ↔ H.265`), la rotación es inmediata (`RESOLUTION_CHANGED` / `CODEC_CHANGED`) registrando `discontinuityNote`.
- Cada `SegmentRecord` almacena: `segmentId`, `cameraId`, `cameraName`, `mode`, `state`, `startMs`, `endMs`, `durationMs`, `codec`, `resolution`, `hasAudio`, `audioCodec`, `sizeBytes`, `filePath`, `contentUri`, `integrityStatus`, `terminationReason`, `protectedFlag` y `discontinuityNote`.
- Las interrupciones reales de red o energía se registran explícitamente y se reflejan como bloques `INTERRUPTION_GAP` en la línea de tiempo (nunca se afirma continuidad perfecta si hubo cortes).
