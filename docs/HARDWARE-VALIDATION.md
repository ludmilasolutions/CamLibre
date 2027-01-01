# CamLibre — Hardware Validation Kit 3.0 (Fase AB — v1.4.0)

Guía práctica y gratuita (USD 0) para validar CamLibre `v1.4.0` (Motor NVR Local, Grabación Segmentada, Línea de Tiempo, Reproductor Histórico, Almacenamiento y Multi-Camera Command Center) en tu teléfono Android físico y en tus cámaras propias autorizadas (`KEUB GXF-59`, ONVIF, RTSP, V380, MJPEG).

> **Privacidad y separación de datos:** Usá archivos de prueba separados de tus archivos personales. La exportación diagnóstica en **Ajustes → Exportar reporte de validación física** excluye contraseñas, tokens, imágenes privadas y contenido multimedia de grabaciones.

---

## 1. Instalación, actualización in-place y verificación de firma

```bash
chmod +x scripts/android-runtime-validate.sh
./scripts/android-runtime-validate.sh build/apk/CamLibre-v1.4.0-release.apk docs/screenshots/mission-04
```

- **SHA-256 `CamLibre-v1.4.0-release.apk`:** `671186a5290c00f3bf5bf07b73cf3a9d265faf0ba8b121b5ff48064fc0803c23`
- **Certificado original preservado (`v1.0.0 → v1.4.0`):** `62c0a8caf6e5c7e6c0e4046d7943a31b1ba5d7522bd679bd2638474f19e6afdc` (`CN=CamLibre, L=Buenos Aires, C=AR`).

---

## 2. Checklist de validación física 3.0 (marcar PASS / FAIL / N/A)

### A. Instalación, migración y cámara física `KEUB GXF-59`
- [ ] Actualización in-place desde `v1.0.0`–`v1.3.0` sin perder perfiles AES-256-GCM ni grupos de monitoreo.
- [ ] Arranque limpio en Android 8–15, App Lock + `FLAG_SECURE`, tema Oscuro/Claro, ES-AR/EN.
- [ ] Conexión autorizada a `KEUB GXF-59` (V380 / RTSP vía `ceshi.ini` si aplica) y cámaras ONVIF/RTSP/MJPEG disponibles.

### B. Motor NVR Local, Grabación y Segmentación (Nuevo en v1.4.0)
- [ ] **Grabación manual:** iniciar, observar cronómetro `● REC` y bytes escritos, detener y confirmar MP4 reproducible en **Grabaciones → Archivos** y en `PlaybackActivity`.
- [ ] **Audio en grabación:** confirmar que el audio viene desactivado por defecto; verificar aviso claro si la grabación es solo video o con audio AAC.
- [ ] **Segmentación automática:** configurar duración de 1 min o 5 min y verificar rotación limpia por keyframe y continuidad en **Grabaciones → Línea de tiempo**.
- [ ] **Grabación continua y Foreground Service:** activar explícitamente en una cámara, confirmar notificación persistente visible con botón **Detener todo** y verificar que tras detener NO se reinicia sola.
- [ ] **Programación horaria:** crear programación (incluyendo cruce de medianoche `22:00 → 06:00`), verificar detección de conflictos y documentar cualquier retraso impuesto por Doze/segundo plano de Android.
- [ ] **Pantalla apagada y pérdida de Wi-Fi:** probar bloqueo de pantalla y corte momentáneo de Wi-Fi; verificar registro de discontinuidad y recuperación.
- [ ] **Recuperación de archivos:** ejecutar **Grabaciones → Resumen → Analizar y recuperar archivos interrumpidos** y verificar clasificación honesta (`RECOVERABLE` / `PARTIALLY_RECOVERABLE` / `CORRUPT`) sin borrado automático de irrecuperables.

### C. Almacenamiento, Retención, Protección, Exportación y Reproducción
- [ ] **Presupuesto y pronóstico:** configurar límite (`1 GB` / `5 GB`) en **Grabaciones → Almacenamiento** y verificar estimación basada en bitrate real.
- [ ] **Retención automática (Opt-in):** confirmar que está OFF por defecto, revisar diálogo de confirmación explícita y comprobar que **nunca** elimina grabaciones protegidas ni archivos fuera de CamLibre.
- [ ] **Grabaciones protegidas y marcadores:** proteger un segmento (`🔒`), agregar marcador local (`★`), intentar borrar y verificar confirmación reforzada.
- [ ] **Reproductor histórico (`PlaybackActivity`):** probar Play/Pause, `-10s`/`+10s`, velocidades `0.5x–4x`, salto de segmentos (`⏮`/`⏭`), exportación sin pérdida y compartir vía `CamLibreFileProvider`.
- [ ] **Estabilidad prolongada (15 min / 30 min / 1 h / 4 h):** medir consumo real de batería (%), temperatura del teléfono y respuesta de protección térmica.

---

## 3. Exportación de resultados sanitizados (Kit 3.0)

1. Ir a **Ajustes → Exportar reporte de validación física**.
2. Verificar que incluye modelo, Android API, `MediaCodec`, perfil de recursos y bloque **`=== CAMLIBRE LOCAL NVR DIAGNOSTICS (SANITIZADO) ===`** sin contraseñas, tokens ni contenido de grabaciones.
3. Copiar o compartir el reporte localmente y adjuntarlo a la revisión del PR #5.
