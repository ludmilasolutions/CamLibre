# CamLibre — Monitor Profesional y Privado de Cámaras Wi-Fi e IP para Android

Aplicación nativa de Android en Java (Android 8.0–15 / API 26–35), **100% gratuita (USD 0), sin publicidad, sin rastreadores, sin telemetría y sin nube obligatoria**, diseñada con foco en privacidad, control local y experiencia de usuario profesional.

> **Transparencia:** Ninguna familia de cámaras se declara `VERIFIED_HARDWARE` ni se presentan capturas simuladas como si fueran de un teléfono real. Consultá el [Registro de 21 Familias](docs/DEVICE-COMPATIBILITY.md), la [Matriz de Compatibilidad](docs/COMPATIBILITY-MATRIX.md) y la [Guía de Validación Física y Visual](docs/HARDWARE-VALIDATION.md).

## Novedades principales en v1.2.0 (Professional UI/UX & Design System 1.0)

- **Identidad visual original & Design System 1.0:**
  - Isotipo vectorial *Optical Aperture Shield*, **Adaptive Launcher Icon + capa Monocromática (Android 13+)**, **Splash Screen nativo** (Android 8–15) y 19 iconos vectoriales propios.
  - Temas **Oscuro, Claro y Sistema** verificados matemáticamente bajo **WCAG 2.2 AA** (`16.4:1` / `17.8:1` en texto principal), áreas táctiles mínimas `48dp`, Edge-to-Edge Android 15 y soporte para **Animaciones reducidas**.
  - **Internacionalización completa:** Español (Argentina, natural y claro) e Inglés (100% paridad de claves y `<plurals>`).
- **Navegación nativa en 3 secciones:**
  - **Mis Cámaras:** Tarjetas 16:9 con *"Última imagen disponible"* (`PreviewCacheManager` acotado y desactivable por privacidad) o lista compacta, grilla 2 columnas en tablets (`>=600dp`), búsqueda segura, favoritas, filtros por ubicación (`Casa`, `Comercio`, `Oficina`, `Depósito`, `Exterior`), ordenamiento y BottomSheet contextual.
  - **Grabaciones y Fotos:** Administrador local sobre `MediaStore`/alcance CamLibre con miniaturas reales, filtros (Todo/Videos/Fotos), abrir, compartir, detalles y borrado confirmado protegido por guardia `isOwnedByCamLibre`.
  - **Ajustes:** Apariencia, Reproducción, Almacenamiento (espacio usado + limpieza segura de caché), Privacidad y Seguridad (**App Lock nativo** con `BiometricPrompt`/`KeyguardManager` + `FLAG_SECURE`), Diagnóstico sanitizado y Acerca de CamLibre.
- **Smart Camera Onboarding 2.0 (6 pasos):**
  - Alta guiada (priorizando búsqueda autorizada en tu Wi-Fi local), etapas reales de verificación (sin porcentajes falsos), contraseñas ocultas con botón Mostrar/Ocultar, personalización y apertura inmediata.
- **Reproductor Profesional y Centro PTZ:**
  - Video con relación de aspecto real, **Pinch-to-Zoom digital (`1.0x–4.0x`), doble toque y pan** claramente diferenciado del zoom óptico, Play/Pause, insignia `LIVE` únicamente con frame real renderizado, cronómetro `● REC mm:ss` y **`PtzControlView`** con `PTZ:Stop` garantizado al soltar, cancelar, salir o tras 12 s.
- **Motor Universal 2.0 & Seguridad preservados:**
  - ONVIF 1.0, RTSP/RTSPS 2.0 (H.264/H.265, IPv6, G.711), V380 2.0, HTTP/HTTPS MJPEG 2.0; contraseñas cifradas con **Android Keystore AES-256-GCM**, `allowBackup="false"` y **50/50 suites QA aprobadas** en un APK liviano de **~235 KB** (`0` dependencias externas).

## Compilación y QA reproducible (50 suites)

```bash
chmod +x build.sh scripts/run-qa.sh
./scripts/run-qa.sh          # Secretos, -Xlint:all, 50 suites QA + Device Lab + APK debug
./build.sh --mode debug      # Compila build/apk/CamLibre-v1.2.0-debug.apk + .sha256
```

Para firma de producción (`--mode release`), consultá [docs/BUILD-AND-SIGNING.md](docs/BUILD-AND-SIGNING.md).

## Documentación

- **Diseño, UX y Accesibilidad (Mission 02):**
  - [Design System 1.0](docs/design/DESIGN-SYSTEM.md) | [Identidad de Marca](docs/design/BRAND-IDENTITY.md) | [Arquitectura UI](docs/design/UI-ARCHITECTURE.md)
  - [Inventario de Pantallas](docs/design/SCREEN-INVENTORY.md) | [Flujos de Usuario](docs/design/USER-FLOWS.md) | [Accesibilidad WCAG 2.2 AA](docs/design/ACCESSIBILITY.md) | [Visual QA](docs/design/VISUAL-QA.md)
- **Motor Universal y Protocolos (Mission 01):**
  - [Universal Camera Engine 2.0](docs/architecture/UNIVERSAL-CAMERA-ENGINE.md) | [ONVIF](docs/protocols/ONVIF.md) | [RTSP/RTSPS](docs/protocols/RTSP.md) | [V380](docs/protocols/V380.md) | [HTTP/MJPEG](docs/protocols/MJPEG.md)
  - [21 Familias de Cámaras](docs/DEVICE-COMPATIBILITY.md) | [Device Lab](docs/DEVICE-LAB.md) | [Hardware Validation Kit](docs/HARDWARE-VALIDATION.md) | [Matriz de Compatibilidad](docs/COMPATIBILITY-MATRIX.md)
- **Auditorías, Pruebas, Seguridad y Rendimiento:**
  - Mission 02: [Auditoría](docs/audit/MISSION-02-AUDIT.md) | [Pruebas QA](docs/audit/MISSION-02-TEST-REPORT.md) | [Seguridad UI](docs/audit/MISSION-02-SECURITY-REPORT.md) | [Rendimiento](docs/audit/MISSION-02-PERFORMANCE.md)
  - Mission 01: [Auditoría](docs/audit/MISSION-01-AUDIT.md) | [Pruebas](docs/audit/MISSION-01-TEST-REPORT.md) | [Seguridad](docs/audit/MISSION-01-SECURITY-REPORT.md) | [Rendimiento](docs/audit/MISSION-01-PERFORMANCE.md)
  - Mission 00: [Auditoría](docs/audit/MISSION-00-AUDIT.md) | [Seguridad](docs/audit/SECURITY-REPORT.md) | [Pruebas](docs/audit/TEST-REPORT.md)
- **Proyecto:** [Roadmap](docs/ROADMAP.md) | [Changelog](CHANGELOG.md) | [Seguridad](SECURITY.md)
