# CamLibre — Direct Stream Recording Pipeline (Fase D & H)

## 1. Remultiplexación directa de video (sin recodificación)

`SegmentWriter` recibe unidades de acceso Annex-B de los adaptadores RTSP/RTSPS, ONVIF o V380 compatibles y escribe directamente en `MediaMuxer` (`MUXER_OUTPUT_MPEG_4`):
- **H.264 (`video/avc`):** exige `SPS (NAL 7)` + `PPS (NAL 8)` completos y un `IDR keyframe (NAL 5)` antes de abrir el contenedor.
- **H.265 / HEVC (`video/hevc`):** exige `VPS (NAL 32)` + `SPS (NAL 33)` + `PPS (NAL 34)` completos y un `IDR (NAL 19/20)` antes de abrir el contenedor.
- **Cero decodificación de video para grabar:** no requiere `Surface` ni `MediaCodec` decodificador.
- **Guardia de timestamps monotónicos:** detecta regresiones PTS (B-frames reordenados o saltos de reloj de la cámara) y aplica incremento monotónico seguro (`+33,3 ms`), contabilizando `nonMonotonicPtsCorrections` para diagnóstico.
- **Cambios de resolución o codec:** si cambian los parameter sets (`VPS`/`SPS`/`PPS`) o el codec (`H.264 ↔ H.265`), `SegmentWriter` solicita rotación inmediata de segmento (`RESOLUTION_CHANGED` / `CODEC_CHANGED`) para nunca corromper un MP4 abierto.

## 2. Política honesta de audio y MJPEG

| Formato de entrada | Comportamiento en v1.4.0 | Transparencia al usuario |
|---|---|---|
| **Audio desactivado (predeterminado)** | Solo pista de video (privacidad por defecto) | Etiquetado `VIDEO_ONLY_BY_POLICY` |
| **AAC (cuando audio está habilitado)** | Pista AAC directa en MP4 (`AudioSpecificConfig`) | Etiquetado `AAC_DIRECT_SUPPORTED` |
| **G.711 A-law / μ-law / IMA-ADPCM** | No se inyectan pistas crudas inválidas en `MediaMuxer` MP4 | Etiquetado `AUDIO_FORMAT_UNSUPPORTED_IN_MP4` (archivo marcado solo video) |
| **MJPEG (HTTP multipart)** | Bloqueado para remux directo a MP4 (`supportsDirectMp4Remux == false`) | Nunca genera MP4 falsos ni corruptos; sugiere capturas o RTSP/ONVIF |

## 3. Finalización atómica en 11 pasos (`SegmentFinalizer`)

1. Detener ingreso de muestras (`FINALIZING`).
2. Cerrar contenedor (`MediaMuxer.stop()` + `release()`).
3. Verificar existencia y tamaño ≥ 32 bytes (`VALIDATING`).
4. Validar estructura ISO-BMFF (`ftyp + moov + mdat`) mediante `Mp4IntegrityChecker`.
5. Copiar/publicar hacia archivo `.publishing` con `fsync`, re-validar copia y renombrar atómicamente al destino final.
6. Confirmar registro `COMPLETED` / `VALID` en `RecordingIndexRepository`.
7. Eliminar el archivo `.tmp` **únicamente** tras el paso 6. Ante cualquier error en pasos 1–6 (verificado con inyección de fallos en `Mission04NvrTests` suite 06), el archivo temporal se conserva intacto como `RECOVERABLE`.
