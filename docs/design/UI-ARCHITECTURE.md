# CamLibre — UI Architecture (v1.2.0)

## 1. Evolución UI: v1.1.0 vs v1.2.0

| Aspecto | v1.1.0 (Mission 01) | v1.2.0 (Mission 02) |
|---|---|---|
| **Navegación** | Pantalla única monolítica con botones de escaneo y diálogos `AlertDialog` | Shell nativo de **3 pestañas** (`Cámaras`, `Grabaciones`, `Ajustes`) con preservación de estado y manejo del botón Atrás |
| **Sistema de diseño** | Colores/drawables fijos oscuros | **Design System 1.0** centralizado (`ThemeManager` + `CamLibreComponents`) con **Tema Oscuro, Claro y Sistema** |
| **Onboarding** | Diálogo único extenso | **`OnboardingActivity`** dedicada en **6 pasos claros** con etapas reales de verificación |
| **Reproductor** | `SurfaceView` estático sin gestos ni Play/Pause | **`StreamActivity`** profesional con **Pinch-to-Zoom / Pan / Doble toque digital**, `PtzControlView`, Play/Pause y cronómetro `REC` real |
| **Grabaciones** | Sin interfaz de administración local | **`RecordingsSectionController`** sobre MediaStore/alcance CamLibre con miniaturas reales y borrado seguro |
| **Ajustes y privacidad** | Menú simple `ceshi.ini` / compatibilidad | **`SettingsSectionController`** completo en 6 categorías + **App Lock nativo** (`BiometricPrompt`/`KeyguardManager` + `FLAG_SECURE`) |
| **Idiomas** | Textos hardcodeados en español | **100% externalizado** en `values/strings.xml` (EN) y `values-es/strings.xml` (ES-AR) con `<plurals>` |

---

## 2. Separación de responsabilidades en capa UI

- **`MainActivity`** (`exported=true`, `Theme.CamLibre.Launch`): Shell principal de 3 pestañas, filtros/búsqueda/favoritos/grilla tablet de *Mis Cámaras*, overlay de App Lock y coordinación de `RecordingsSectionController` y `SettingsSectionController`.
- **`OnboardingActivity`** (`exported=false`): Flujo guiado de 6 pasos + edición de perfiles existentes, conectado exclusivamente a `CameraDiscoveryManager`, `SmartOnboardingController` y `CameraStore`.
- **`StreamActivity`** (`exported=false`, `Theme.CamLibre.Fullscreen`): Reproductor en vivo conectado exclusivamente a `CameraConnectionManager` y `CameraSession`, con gestos digitales, `PtzControlView`, captura a `PreviewCacheManager` y exportación atómica a MediaStore.
- **Preparado para Mission 03 / Mission 04:** La navegación inferior y `CameraConnectionManager` (mapa multi-sesión) permiten sumar *Centro Multicámara* y *Eventos* en futuras misiones sin reescribir `StreamActivity` ni el Design System, y **no muestran pestañas falsas o incompletas hoy**.
