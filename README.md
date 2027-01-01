# CamLibre — Visor Universal de Cámaras Wi-Fi para Android (Sin Publicidad)

App nativa de Android (100% libre de anuncios, rastreadores y nube obligatoria) pensada para cámaras **V380 / V380 Pro** y cualquier cámara Wi-Fi estándar (**RTSP, ONVIF, HTTP/MJPEG**).

## Descarga directa (Android 8.0+)
- **[Descargar CamLibre-v1.0.apk (66 KB)](https://github.com/ludmilasolutions/CamLibre/raw/main/releases/CamLibre-v1.0.apk)**

## Características
- **Protocolo nativo V380 / V380 Pro (LAN puerto 8800)**:
  - Autenticación doble AES-128-ECB con detección automática de firmware clásico (`v2`) y moderno (`v31`).
  - Video en vivo H.264 / H.265 acelerado por hardware (`MediaCodec`).
  - Audio en vivo IMA-ADPCM 8kHz (`AudioTrack`) con botón de silencio.
  - Control **PTZ** (arriba/abajo/izquierda/derecha) y **Luz / Visión nocturna** (Auto / On / Off).
  - Selector de calidad **HD / SD**.
- **Soporte Universal**:
  - **RTSP sobre TCP** (H.264 y H.265/HEVC, autenticación Basic y Digest MD5).
  - **HTTP / MJPEG** y snapshots JPEG (ESP32-CAM, IP Webcam, cámaras web locales).
  - **Escáner automático de red Wi-Fi 3-en-1**: descubrimiento UDP V380 (`10008/10009`), ONVIF WS-Discovery (`239.255.255.250:3702`) y sondeo rápido de puertos `8800`/`554` en la red local.
- **Extras útiles**:
  - Captura de fotos a la galería (`Pictures/CamLibre`).
  - Grabación directa de video `.mp4` (`Movies/CamLibre`) sin recodificar.
  - Exportador integrado de `ceshi.ini` para desbloquear RTSP/ONVIF por microSD en cámaras V380 Pro compatibles.

## Compilación
```bash
chmod +x build.sh
./build.sh
```
El APK firmado listo para instalar se genera en `build/apk/CamLibre-v1.0.apk`.
