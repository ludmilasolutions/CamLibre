# CamLibre — Screen Inventory (v1.2.0)

| # | Pantalla / Sección | Clase principal | Propósito y capacidades reales |
|---|---|---|---|
| 1 | **Splash Screen** | `Theme.CamLibre.Launch` | Arranque instantáneo con isotipo vectorial en Android 8–11 y API nativa `SplashScreen` en Android 12–15. |
| 2 | **App Lock Overlay** | `MainActivity` + `AppLockManager` | Bloqueo opcional mediante biometría o credenciales del dispositivo + `FLAG_SECURE` en Recientes. |
| 3 | **Tab 1 — Mis Cámaras** | `MainActivity` | Lista en tarjetas 16:9 o modo compacto, 2 columnas en tablets (`>=600dp`), búsqueda segura, chips de ubicación/favoritas, ordenamiento, vista previa local etiquetada *"Última imagen disponible"* y menú contextual en BottomSheet. |
| 4 | **Asistente Onboarding (Pasos 1–6)** | `OnboardingActivity` | Paso 1: Método (Wi-Fi primero, IP, ONVIF, RTSP/RTSPS, V380, MJPEG); Paso 2: Descubrimiento LAN con progreso real y confianza; Paso 3: Credenciales + mostrar/ocultar; Paso 4: Prueba por etapas reales; Paso 5: Nombre/ubicación/favorito/calidad; Paso 6: Confirmación y apertura inmediata. |
| 5 | **Reproductor Profesional en Vivo** | `StreamActivity` | Video con relación de aspecto real, gestos de zoom digital (`1.0x–4.0x`) y pan, HUD ocultable con toque simple, Play/Pause, Audio, Foto, Grabación MP4 con cronómetro `● REC`, Calidad HD/SD, Luz, Pantalla completa, Diagnóstico y acceso a configuración. |
| 6 | **Centro de Control PTZ** | `PtzControlView` | Pad direccional con Stop automático al soltar/cancelar/salir + timeout de seguridad de 12 s, Zoom óptico (si soportado) y Presets (si soportados). |
| 7 | **Tab 2 — Grabaciones y Fotos** | `RecordingsSectionController` | Administración de MP4 y JPEG locales creados por CamLibre, miniaturas reales asíncronas, filtros (Todo/Videos/Fotos), orden por fecha, abrir, compartir, detalles y eliminación segura confirmada. |
| 8 | **Tab 3 — Ajustes** | `SettingsSectionController` | 6 secciones: Apariencia (Tema/Vista/Movimiento reducido), Reproducción, Almacenamiento (uso real + limpieza de caché), Privacidad y Seguridad (vistas previas, App Lock, Keystore, advertencia protocolos heredados), Diagnóstico/Herramientas (21 familias, exportación sanitizada, `ceshi.ini`) y Acerca de CamLibre. |
| 9 | **Panel de Diagnóstico Sanitizado** | `CamLibreComponents.showDiagnosticPanel` | Informe local sin contraseñas ni tokens con botones Copiar y Compartir. |
