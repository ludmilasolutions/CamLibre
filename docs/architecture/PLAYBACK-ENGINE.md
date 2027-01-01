# CamLibre — Local Playback Engine & Multi-Camera Historical Playback (Fases L & M)

## 1. Reproductor local (`PlaybackEngine` + `PlaybackActivity`)

Utiliza APIs multimedia nativas de Android (`VideoView` / `MediaPlayer` + `PlaybackParams` en API 23+) sin dependencias externas:
- **Controles:** Reproducir/Pausar, avance/retroceso `±10 s`, barra de búsqueda temporal, silenciar/activar audio, salto entre segmentos (`⏮`/`⏭`), proteger/desproteger, agregar marcador local, exportar sin pérdida (`RecordingExportManager`) y compartir mediante URI seguro (`CamLibreFileProvider`).
- **Velocidades compatibles:** `0,5×`, `1,0×`, `1,5×`, `2,0×`, `4,0×` en Android API 23+ (`PlaybackEngine.getSupportedPlaybackSpeeds`). Nunca expone velocidades no soportadas por la API.
- **Transiciones entre segmentos (`advanceToNextSegment`):** omite segmentos `CORRUPT`/`UNAVAILABLE` informando explícitamente cuántos se saltaron, detecta y comunica discontinuidades (`gap >= 3 s`), cambios de codec/resolución y pistas sin audio.

## 2. Reproducción histórica multicámara (Fase M)

- `RecordingTimelineEngine.alignMultiCameraReference(...)` alinea hasta **4 cámaras** alrededor de una hora de referencia reportando disponibilidad individual honesta (sin afirmar sincronización exacta cuadro a cuadro ante relojes de cámaras desincronizados).
- `PlaybackEngine.planMultiCameraPlayback(requestedCameras, budget, activeLiveRecordings)` respeta el presupuesto `maxHistoricalPlaybacks` del Smart Resource Manager 2.0, **nunca** sacrifica grabaciones activas y ofrece automáticamente **modo secuencial (1 cámara por vez)** en hardware limitado.
