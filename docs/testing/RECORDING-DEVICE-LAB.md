# CamLibre — Recording Device Lab (Fase X — v1.4.0)

## 1. Escenarios sintéticos y de inyección de fallos (`tests/Mission04NvrTests.java`)

El laboratorio local gratuito se amplió con `SyntheticMp4MuxerSink` (generación ISO-BMFF `ftyp + moov + mdat` válida y parcial sin `moov`) y `StageFaultHook` en `SegmentFinalizer`, utilizando **cero** cámaras públicas de terceros y **cero** grabaciones privadas:

| Categoría | Escenarios verificados en `Mission04NvrTests` |
|---|---|
| **Codecs y formatos** | H.264 (SPS+PPS+IDR), H.265 (VPS+SPS+PPS+IDR), AAC directo, G.711 reportado honestamente como no-MP4 crudo, rechazo honesto de MJPEG directo, grabación sin audio por privacidad. |
| **Segmentación y formato dinámico** | Espera estricta de keyframe, corrección de timestamps no monotónicos (B-frames), rotación alineada a keyframe por duración, rotación automática por cambio de resolución (`SPS`) y cambio de codec (`H.264 → H.265`). |
| **Finalización atómica e inyección de fallos** | Inyección de `IOException` en `CLOSE_CONTAINER`, `VALIDATE_MP4`, `PUBLISH_FILE` y `UPDATE_INDEX`: confirma en todos los casos que el temporal **nunca** se borra prematuramente. |
| **Recuperación y reconciliación** | Temporales válidos recuperados vía copia verificada; MP4 sin `moov` clasificados `PARTIALLY_RECOVERABLE` y preservados; corruptos preservados hasta autorización explícita; rutas duplicadas y faltantes reconciliadas. |
| **Almacenamiento, retención y seguridad** | Presupuesto acotado al disco real, bloqueo de path traversal (`../`), rechazo de URIs remotos, opt-in obligatorio de retención, inmunidad de protegidos/activos/externos, confirmación reforzada de borrado, cancelación inmediata de exportación. |
| **Programaciones y concurrencia** | Cruce de medianoche (`22:00 → 06:00`) con zona horaria `America/Argentina/Buenos_Aires`, solapamiento entre programaciones, aislamiento ante fallo simulado `ENOSPC` en cámara vecina, 1/2/4 cámaras concurrentes y 0 fugas de threads. |

## 2. Separación estricta frente a Android real

Las pruebas del Recording Device Lab ejecutan sobre JVM con un `MuxerSink` sintético y un backend de índice en memoria. **No** sustituyen la validación en un teléfono Android real con `android.media.MediaMuxer`, `MediaExtractor`, `MediaPlayer`, `SQLiteOpenHelper`, `MediaStore` y restricciones reales de Foreground Service.
