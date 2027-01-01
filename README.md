# CamLibre — Visor Local de Cámaras Wi-Fi para Android (Sin Publicidad)

Aplicación nativa de Android en Java (Android 8.0–15 / API 26–35), **100% sin publicidad, sin rastreadores y sin nube obligatoria**, diseñada para visualizar cámaras IP propias o autorizadas en tu red Wi-Fi local.

> **Aviso de compatibilidad realista:** No todas las cámaras Wi-Fi del mercado exponen protocolos abiertos. Consultá la [Matriz de Compatibilidad](docs/COMPATIBILITY-MATRIX.md) para ver qué está verificado mediante pruebas automatizadas y qué requiere validación en hardware físico.

## Características principales (v1.0.1)
- **Seguridad y privacidad local:**
  - Contraseñas cifradas en reposo con **Android Keystore (AES-256-GCM)** y migración automática sin pérdida desde `v1.0.0`.
  - Backup en la nube y transferencia de credenciales deshabilitados (`allowBackup="false"`, `backup_rules.xml`, `data_extraction_rules.xml`).
  - Sanitización de URLs, errores y reportes diagnósticos (sin fugas de contraseñas ni tokens).
- **Motor V380 / V380 Pro LAN (puerto `8800`):**
  - Autenticación doble AES-128-ECB con soporte para firmware clásico (`v2`) y moderno (`v31`) sobre LAN no cifrada.
  - Video H.264/H.265 por hardware (`MediaCodec`), audio IMA-ADPCM 8 kHz (`AudioTrack`), controles PTZ, luz (`Auto/On/Off`) y calidad `HD/SD`.
  - Detección clara de firmwares V380 Pro que cifran el stream LAN (CamLibre **no** elude cifrados propietarios) + exportador de `ceshi.ini` para firmwares que admitan habilitar RTSP por microSD.
- **Soporte RTSP, ONVIF y HTTP/MJPEG:**
  - **RTSP sobre TCP (interleaved):** H.264 y H.265, autenticación Basic y Digest (RFC 2069 + RFC 2617 `qop=auth`), control de secuencia RTP y buffers acotados.
  - **HTTP/MJPEG y snapshots:** límite de 4 MB por imagen, validación de dimensiones y bloqueo de redirecciones cross-host.
  - **Escáner LAN privado (RFC 1918):** descubrimiento UDP V380 (`10008/10009`), ONVIF WS-Discovery (`3702`) y sondeo de puertos respetando la máscara de subred real, distinguiendo claramente cámaras verificadas de puertos abiertos sin confirmar.
- **Grabación, fotos y diagnóstico local:**
  - Capturas JPEG y grabaciones MP4 (**solo video, sin audio**) validadas mediante `Mp4IntegrityChecker` (átomos `ftyp`/`moov`/`mdat`) y escritas de forma atómica con `MediaStore` (`IS_PENDING`).
  - Panel **Diag** integrado con métricas en tiempo real e informe copiable 100% sanitizado.

## Compilación y pruebas rápidas

```bash
chmod +x build.sh scripts/run-qa.sh
./scripts/run-qa.sh          # Escaneo de secretos, 22 suites QA y APK debug verificado
./build.sh --mode debug      # Compila build/apk/CamLibre-v1.0.1-debug.apk + .sha256
```

Para compilación de producción (`--mode release`), consultá [docs/BUILD-AND-SIGNING.md](docs/BUILD-AND-SIGNING.md).

## Documentación
- [Auditoría Mission 00](docs/audit/MISSION-00-AUDIT.md)
- [Reporte de Seguridad](docs/audit/SECURITY-REPORT.md)
- [Reporte de Pruebas QA](docs/audit/TEST-REPORT.md)
- [Arquitectura](docs/ARCHITECTURE.md)
- [Matriz de Compatibilidad](docs/COMPATIBILITY-MATRIX.md)
- [Compilación y Firma](docs/BUILD-AND-SIGNING.md)
- [Roadmap](docs/ROADMAP.md)
- [Changelog](CHANGELOG.md) | [Política de Seguridad](SECURITY.md)
