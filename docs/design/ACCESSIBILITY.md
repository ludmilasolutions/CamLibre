# CamLibre — Accessibility Compliance Guide (Fase L)

**Referencia:** WCAG 2.2 Nivel AA y directrices oficiales de accesibilidad Android.

---

## 1. Contraste de color verificado automáticamente (`testDesignSystemWcag22ContrastDarkAndLight`)

| Par de color | Modo Oscuro | Modo Claro | Requisito WCAG 2.2 AA | Estado |
|---|---|---|---|---|
| Texto principal sobre superficie | **`16.43:1`** | **`17.85:1`** | `>= 4.5:1` (`>= 7.0:1` AAA) | **PASS (AAA)** |
| Texto secundario sobre superficie | **`6.88:1`** | **`7.58:1`** | `>= 4.5:1` | **PASS (AA+)** |
| Botón primario (`onPrimary` sobre `primary`) | **`5.86:1`** | **`5.43:1`** | `>= 4.5:1` | **PASS (AA+)** |
| Estado de error sobre superficie | **`6.38:1`** | **`4.83:1`** | `>= 4.5:1` | **PASS (AA)** |
| Estado de éxito / advertencia sobre superficie | `>= 4.5:1` | `>= 4.5:1` | `>= 4.5:1` | **PASS (AA)** |

---

## 2. Controles táctiles, TalkBack y adaptabilidad

- **Áreas táctiles mínimas (`48dp × 48dp`):** Todos los `PrimaryButton`, `SecondaryButton`, `IconButton`, pestañas de `BottomNavBar`, controles de `PtzControlView`, `Switch` y `EditText` respetan `minHeight >= 48dp` (`minWidth >= 48dp` en botones de ícono).
- **Content Descriptions & TalkBack:** Todos los botones de ícono (búsqueda, vista, agregar, estrella favorita, menú contextual, flechas PTZ, stop, audio, foto, grabar, pantalla completa, compartir) incluyen `contentDescription` localizado en Español e Inglés.
- **Estados sin depender solo del color:** `CameraStatusIndicator` combina símbolo distintivo (`●`, `○`, `!`, `▲`, `◇`), etiqueta textual clara y color con contraste AA.
- **Escalado de texto (`sp`):** Toda la tipografía usa unidades `sp` dentro de contenedores `ScrollView` / `WRAP_CONTENT` para soportar tamaños de fuente grandes sin recortar botones.
- **Reducción de movimiento:** `ThemeManager.shouldReduceMotion()` respeta el ajuste interno **Animaciones reducidas** y la preferencia del sistema Android (`ANIMATOR_DURATION_SCALE`).
- **Edge-to-Edge Android 15 y Tablets:** `ThemeManager.applyEdgeToEdgePadding()` aplica `WindowInsets` (`systemBars | displayCutout`) en Android 8–15, y `MainActivity` adapta la lista de tarjetas a **2 columnas** en pantallas `>= 600dp` y orientación horizontal amplia.

---

## 3. Verificación pendiente en dispositivo real

La auditoría interactiva con **TalkBack** activado y prueba manual con escala de fuente 200% en dispositivos físicos Android 8–15 queda documentada como paso obligatorio en [`docs/design/VISUAL-QA.md`](VISUAL-QA.md) y [`docs/HARDWARE-VALIDATION.md`](../HARDWARE-VALIDATION.md).
