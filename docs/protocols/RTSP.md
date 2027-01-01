# CamLibre — RTSP Engine 2.0 Specification

**Implementación:** `com.camlibre.app.protocol.RtspClient`, `com.camlibre.app.protocol.RtspAdapter`, `com.camlibre.app.media.G711AudioPlayer`  
**Estado de verificación:** `VERIFIED_SIMULATION` (Device Lab local); **pendiente validación en hardware físico**.

---

## 1. Capacidades implementadas

- **Transporte principal:** RTSP sobre TCP con RTP/RTCP intercalado (`RTP/AVP/TCP;unicast;interleaved=0-1` para video y `2-3` para audio). Preserva 100% el soporte TCP de Mission 00.
- **Transporte cifrado:** **RTSPS (RTSP sobre TLS)** con verificación estricta de certificados y hostname (`EndpointIdentificationAlgorithm = "HTTPS"`). Nunca acepta certificados inválidos silenciosamente.
- **Direccionamiento:** IPv4, **IPv6** (`rtsp://[::1]:554/...`) y hostnames locales.
- **Códecs de video:** H.264 (RFC 6184: Single NAL, STAP-A, FU-A) y H.265/HEVC (RFC 7798: Single NAL, AP, FU) con extracción de VPS/SPS/PPS desde SDP (`sprop-parameter-sets`, `sprop-vps`, `sprop-sps`, `sprop-pps`).
- **Audio estándar:** **G.711 A-law (`PCMA`, PT 8)** y **G.711 μ-law (`PCMU`, PT 0)** a 8 kHz mono en pista intercalada `2-3`, decodificados en Java puro (`G711AudioPlayer`).
- **Autenticación:** HTTP/RTSP **Basic** y **Digest** (MD5 RFC 2069 y RFC 2617 `qop=auth` con `nc`, `cnonce` y `opaque`). Detención inmediata sin reintentos infinitos ante `401 Unauthorized` permanente.
- **Gestión de sesiones y Keepalive:** Parsing de `Session` + `timeout`, envío periódico de `OPTIONS`/`GET_PARAMETER` y `TEARDOWN` limpio al cerrar.
- **Selección de stream:** Soporte de stream principal (HD) y secundario (SD) cuando el perfil dispone de `secondaryStreamUrl` o perfiles ONVIF.
- **Resiliencia multimedia:** Verificación de secuencia RTP en paquetes fragmentados (descarta FU-A/FU corruptos ante pérdida de paquetes y recupera en el siguiente keyframe), soporte para cambios de resolución (nuevo SPS/PPS en vuelo) y tope de memoria de 4 MB por unidad fragmentada.
- **Sondeo acotado (`probeRtsp`):** Validación rápida de conectividad, credenciales y pistas SDP antes de guardar un perfil en el asistente de incorporación.

---

## 2. Evaluación técnica de opciones no habilitadas por defecto

- **RTP sobre UDP:** Evaluado; no habilitado como transporte principal en `v1.1.0` porque en redes Wi-Fi domésticas con NAT/aislamiento de clientes y ahorro energético Android presenta pérdida frecuente de paquetes y requiere apertura de puertos UDP efímeros sin beneficio medible sobre TCP intercalado en LAN. Se mantiene RTSP/TCP como transporte determinista y verificable.
- **Audio AAC sobre RTSP (RFC 3640):** Evaluado; no habilitado todavía en `v1.1.0` para evitar introducir regresiones de sincronización AV sin validación con hardware físico. Solo se habilitó G.711 A-law/μ-law, completamente probado mediante el Device Lab.

---

## 3. Límites de seguridad y memoria

- `MAX_LINE_BYTES = 8 KB`
- `MAX_HEADERS = 64`
- `MAX_SDP_BYTES = 128 KB`
- `MAX_FU_FRAME_BYTES = 4 MB`
- `MAX_CONSECUTIVE_RETRIES = 8` (con backoff exponencial; `0` reintentos ante `401` o error TLS)
- Sanitización completa de URLs y mensajes de error vía `UrlSanitizer` (nunca expone credenciales en logs ni subtítulos).
