# CamLibre — Stream Scheduler & Connection Health

## 1. `StreamScheduler` (`com.camlibre.app.multicam.StreamScheduler`)

Coordina la apertura y reconexión de múltiples cámaras locales para evitar picos simultáneos de CPU, sockets y ancho de banda WiFi (tormentas de reconexión).

### Parámetros y políticas

- **Inicio escalonado (`STAGGER_DELAY_MS = 180 ms`):** Al abrir una cuadrícula de N cámaras, el slot `k` se programa en `k × 180 ms` sobre un pool acotado (`ScheduledThreadPoolExecutor` de 2 hilos daemon).
- **Backoff exponencial con jitter ±20%:**
  - Base: `1.500 ms` (`1.200–1.800 ms` con jitter).
  - Máximo: `30.000 ms`.
  - Máximo de reintentos automáticos por caída continua: `MAX_RECONNECT_ATTEMPTS = 6`.
- **Cancelación inmediata:** `cancel(cameraId)` y `cancelAll()` cancelan instantáneamente cualquier `ScheduledFuture` pendiente al salir de la cuadrícula o cambiar de grupo.

### Bloqueo estricto de reintentos (Seguridad)

`StreamScheduler.isAutoRetryAllowed(CameraError)` devuelve `false` (retornando `-1` y **sin programar ninguna tarea**) ante:
- `AUTH_FAILED` (credenciales rechazadas — evita bloqueo de cuenta en la cámara).
- `CERTIFICATE_ERROR` (certificado TLS inválido).
- `FIRMWARE_UNSUPPORTED` (stream propietario cifrado no soportado).
- `CLOUD_DEPENDENT` (dispositivo dependiente de nube sin stream local).
- `UNAUTHORIZED_ENDPOINT` (endpoint fuera de la LAN autorizada).
- `RTSP_DISABLED` / `ONVIF_UNAVAILABLE` / `STREAM_INCOMPATIBLE`.

## 2. `ConnectionHealthMonitor` (`com.camlibre.app.multicam.ConnectionHealthMonitor`)

Mantiene un `HealthSnapshot` por `cameraId` únicamente con valores medidos (sin estimaciones ficticias):
- `connectStartedAtMs`, `firstFrameAtMs` → `getTimeToFirstFrameMs()`.
- `lastFrameAtMs` → `isStalled(nowMs)` cuando transcurren > `12.000 ms` sin recibir frames tras haber iniciado reproducción.
- `renderedFps`, `receivedKbps`, `estimatedBytesReceived`, `reconnectCount`, `droppedFrames`, `decoderState`, `currentQuality`, `resolution`, `codec`, `lastError`.
