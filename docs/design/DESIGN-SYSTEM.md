# CamLibre — Design System 1.0

**Versión:** `v1.2.0` (`versionCode=4`)  
**Implementación:** `app/src/main/java/com/camlibre/app/ui/design/` (`ThemeManager`, `CamLibreComponents`, `PtzControlView`, `AppLockManager`) + `app/src/main/res/values/{attrs,colors,dimens,styles}.xml` + `values-v31/styles.xml`.

---

## 1. Tokens de color (WCAG 2.2 AA verificados matemáticamente)

| Token semántico | Modo Oscuro (`DARK_PALETTE`) | Modo Claro (`LIGHT_PALETTE`) | Contraste verificado |
|---|---|---|---|
| `clColorBackground` | `#0B0F14` | `#F4F7FB` | Base de pantalla |
| `clColorSurface` | `#131922` | `#FFFFFF` | Tarjetas y navegación |
| `clColorElevatedSurface` | `#1C2430` | `#E8EEF6` | Botones secundarios / contenedores |
| `clColorPrimary` | `#438CFF` | `#1D64D8` | `5.86:1` (oscuro) / `5.43:1` (claro) |
| `clColorOnPrimary` | `#06101C` | `#FFFFFF` | Sobre `clColorPrimary` |
| `clColorSecondary` | `#22D3EE` | `#0891B2` | Acento técnico / zoom digital |
| `clColorTextPrimary` | `#F4F7FB` | `#0F172A` | **`16.43:1`** (oscuro) / **`17.85:1`** (claro) |
| `clColorTextSecondary` | `#94A3B8` | `#475569` | **`6.88:1`** (oscuro) / **`7.58:1`** (claro) |
| `clColorSuccess` | `#22C55E` | `#15803D` | `>= 4.5:1` sobre superficie |
| `clColorWarning` | `#F59E0B` | `#B45309` | `>= 4.5:1` sobre superficie |
| `clColorError` | `#F87171` (`#EF4444` sólido) | `#DC2626` | **`6.38:1`** (oscuro) / **`4.83:1`** (claro) |
| `clColorDivider` | `#293241` | `#CBD5E1` | Trazos `1dp` |

---

## 2. Escala tipográfica, espaciados y radios (`res/values/dimens.xml`)

- **Espaciados:** `xs=4dp`, `sm=8dp`, `md=12dp`, `lg=16dp`, `xl=24dp`, `xxl=32dp`.
- **Radios:** `sm=8dp`, `md=12dp`, `lg=16dp`, `pill=999dp`.
- **Touch targets mínimos:** `48dp × 48dp` en todos los botones, íconos, tabs y switches.
- **Tipografía (`sp` escalable):** Display `24sp`, Title `18–19sp`, Subtitle `15–16sp`, Body `14sp`, Caption `12sp`, Badge `11sp`.

---

## 3. Catálogo de componentes reutilizables

| Componente Design System | Implementación | Uso |
|---|---|---|
| `CamLibreToolbar` | `CamLibreComponents.createToolbar(...)` | Encabezados con isotipo, subtítulo y acciones 48dp |
| `CameraCard` + `CameraPreview` | `CamLibreComponents.createCameraCard(...)` | Vista de tarjetas 16:9 y vista compacta |
| `CameraStatusIndicator` | `CamLibreComponents.createStatusPill(...)` | 8 estados reales con símbolo + texto + color |
| `PrimaryButton` / `SecondaryButton` / `IconButton` | `CamLibreComponents.create*Button(...)` | Ripple nativo + radios + contraste AA |
| `EmptyStateView` / `LoadingStateView` / `ErrorStateView` | `CamLibreComponents.create*State(...)` | Estados vacíos, carga real y errores en 3 partes |
| `BottomNavigation` | `CamLibreComponents.BottomNavBar` | 3 secciones: Cámaras, Grabaciones, Ajustes |
| `BottomSheet` | `CamLibreComponents.showBottomSheet(...)` | Acciones contextuales sin saturar tarjetas |
| `PtzControl` | `PtzControlView` | Pad direccional + Stop + Zoom óptico + Presets |
| `RecordingIndicator` | `StreamActivity.txtRecordingBadge` | Indicador `● REC mm:ss` con cronómetro real |
| `SettingsRow` | `CamLibreComponents.createSettingsRow` / `ToggleRow` | Filas táctiles y switches de Ajustes |
| `ConfirmationDialog` | `CamLibreComponents.showConfirmationDialog(...)` | Confirmación de eliminaciones destructivas |
| `DiagnosticPanel` | `CamLibreComponents.showDiagnosticPanel(...)` | Visor, copia y compartición de diagnóstico sanitizado |

---

## 4. Motion Design (`ThemeManager`)

- Animaciones nativas breves (`ANIM_FAST_MS = 140ms`, `ANIM_STANDARD_MS = 220ms`) y feedback `RippleDrawable`.
- Respeta tanto el ajuste interno **Animaciones reducidas** (`AppPreferences.isReducedMotion()`) como el ajuste del sistema Android (`Settings.Global.ANIMATOR_DURATION_SCALE == 0`).
- Cero cargas simuladas ni animaciones decorativas que retrasen acciones.
