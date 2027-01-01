# CamLibre — HTTP / HTTPS MJPEG & Snapshot Engine 2.0

**Implementación:** `com.camlibre.app.protocol.MjpegClient`, `com.camlibre.app.protocol.MjpegAdapter`  
**Estado de verificación:** `VERIFIED_SIMULATION` (Device Lab local); **pendiente validación física en ESP32-CAM y cámaras HTTP reales**.

---

## 1. Capacidades soportadas

- **Protocolos:** `http://` y `https://` (TLS validado contra el almacén de confianza del sistema; rechaza certificados inválidos con `CERTIFICATE_ERROR`).
- **Formatos:**
  - Streams continuos `multipart/x-mixed-replace` (MJPEG clásico de ESP32-CAM, cámaras IP ligeras y servidores locales).
  - Snapshots periódicos `image/jpeg` con polling controlado.
- **Autenticación:** HTTP **Basic** y **Digest** (desafío `401 WWW-Authenticate` con soporte `qop=auth`). Detención inmediata ante rechazo `401`/`403` permanente.
- **Control de FPS:** Pacing configurable (`maxFps`, predeterminado `15 FPS`) para evitar saturación de CPU y del hilo principal Android.
- **Capacidades reales declaradas:** `video=true`, `snapshots=true`, `authentication=true`, `secureTransport=(scheme == https)`. **No muestra controles falsos de PTZ, audio, luz ni grabación MP4 H.264.**

---

## 2. Protecciones de memoria y seguridad

- **Tope de tamaño por frame:** `MAX_FRAME_BYTES = 4 MB` en `readBoundedStream()` y decodificación JPEG.
- **Validación previa de dimensiones (`inJustDecodeBounds`):** Rechaza imágenes con ancho/alto inválidos o mayores a `4096 px` y calcula `inSampleSize` seguro (`computeSafeSampleSize`) antes de asignar memoria de `Bitmap`.
- **Anti-acumulación de Bitmaps:** Recicla/reemplaza referencias en `MediaPipeline` y descarta frames atrasados en lugar de encolar bitmaps en el hilo UI.
- **Protección de credenciales en redirecciones (`isRedirectSafe`):**
  - `setInstanceFollowRedirects(false)` en `HttpURLConnection`.
  - Bloquea redirecciones a otros hosts (`UNAUTHORIZED_ENDPOINT`) y bloquea degradaciones `HTTPS -> HTTP` para impedir robo de encabezados `Authorization`.

---

## 3. Compatibilidad con ESP32-CAM y dispositivos HTTP documentados

En el Device Lab (`MockMjpegServer`), `MjpegAdapter` se validó con:
- Streams multipart (`Content-Type: multipart/x-mixed-replace; boundary=frame`, equivalente al firmware oficial Espressif `CameraWebServer` en `/stream` o puerto `81/stream`).
- Snapshots JPEG (`/capture` o `/snapshot.jpg`) con autenticación HTTP Digest.
- Bloqueo de redirecciones cross-host y rechazo de certificados HTTPS autofirmados no confiables.

La certificación en placa física **ESP32-CAM** se mantiene marcada como `VERIFIED_SIMULATION` hasta ejecutarse sobre hardware real.
