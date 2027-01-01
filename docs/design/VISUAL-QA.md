# CamLibre — Visual Quality Assurance Matrix (Fase Q)

**Versión evaluada:** `v1.2.0` (`versionCode=4`)  
**Estado de entorno de ejecución:** Esta máquina virtual Linux cloud (`Ubuntu 24.04`) **no dispone de `/dev/kvm` ni de emulador Android / dispositivo físico conectado**. Por rigor y transparencia, **no se generaron capturas simuladas ni mockups presentados como capturas reales**.

---

## 1. Verificaciones visuales y estructurales ejecutadas automáticamente

- Compilación y enlace de recursos (`aapt2 compile` + `aapt2 link`) para `minSdk 26` – `targetSdk 35`: **PASS** (0 errores, 0 warnings).
- Verificación matemática de contraste WCAG 2.2 AA en `DARK_PALETTE` y `LIGHT_PALETTE`: **PASS**.
- Verificación de paridad 100% de recursos de idioma `values/strings.xml` (EN) y `values-es/strings.xml` (ES-AR) + `<plurals>`: **PASS** (`aapt2 dump badging` confirma `locales: '--_--' 'es'`).
- Verificación de Adaptive Launcher Icon + Monochrome Android 13+ (`mipmap-anydpi-v26/ic_launcher.xml`): **PASS**.
- Verificación de `res/values-v31/styles.xml` (Splash Screen Android 12–15): **PASS**.

---

## 2. Matriz de validación visual física / emulador (Pendiente de ejecución en dispositivo)

Ejecutar esta matriz sobre `CamLibre-v1.2.0-release.apk` o `CamLibre-v1.2.0-debug.apk` y guardar las capturas reales resultantes en `docs/screenshots/mission-02/`:

| Dimensión / Resolución | Oscuro | Claro | Texto 150–200% | ES-AR | EN | Estado |
|---|---|---|---|---|---|---|
| `360 × 640 dp` (compacto gama baja) | `[ ]` | `[ ]` | `[ ]` | `[ ]` | `[ ]` | Pendiente dispositivo/emulador |
| `360 × 800 dp` (estándar 20:9) | `[ ]` | `[ ]` | `[ ]` | `[ ]` | `[ ]` | Pendiente dispositivo/emulador |
| `393 × 852 dp` (moderno con notch/isla) | `[ ]` | `[ ]` | `[ ]` | `[ ]` | `[ ]` | Pendiente dispositivo/emulador |
| `412 × 915 dp` (pantalla grande edge-to-edge) | `[ ]` | `[ ]` | `[ ]` | `[ ]` | `[ ]` | Pendiente dispositivo/emulador |
| `>= 600 dp` (Tablet / grilla 2 columnas) | `[ ]` | `[ ]` | `[ ]` | `[ ]` | `[ ]` | Pendiente dispositivo/emulador |
| Orientación horizontal (Reproductor + Home) | `[ ]` | `[ ]` | `[ ]` | `[ ]` | `[ ]` | Pendiente dispositivo/emulador |

### Checklist de pantallas a capturar en `docs/screenshots/mission-02/`
1. `01-home-empty-dark.png` & `02-home-empty-light.png`
2. `03-home-cameras-cards.png` & `04-home-cameras-compact.png`
3. `05-onboarding-step1-methods.png`, `06-onboarding-step2-discovery.png`, `07-onboarding-step4-stages.png`
4. `08-player-live-portrait.png`, `09-player-live-landscape-ptz.png`, `10-player-digital-zoom.png`
5. `11-recordings-list.png` & `12-settings-center.png`
6. `13-error-auth-failed.png` & `14-app-lock.png`
