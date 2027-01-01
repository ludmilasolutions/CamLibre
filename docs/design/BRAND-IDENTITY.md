# CamLibre — Brand Identity Guidelines

**Versión:** `v1.2.0`  
**Valores de marca:** Libertad • Privacidad • Control • Independencia • Seguridad • Tecnología • Simplicidad.

---

## 1. Isotipo original: *Optical Aperture Shield*

El isotipo de **CamLibre** fue diseñado desde cero en formato vectorial puro (`VectorDrawable`, sin logos de terceros):

- **Arco C abierto (`#438CFF`):** Representa la inicial **C** de CamLibre y la apertura/libertad de estándares abiertos frente a ecosistemas cerrados en la nube.
- **Anillo óptico de precisión (`#F4F7FB`):** Representa control, foco y vigilancia confiable.
- **Núcleo de lente y punto de señal local (`#22D3EE`):** Simbolizan transmisión directa en red local sin intermediarios.

Legible incluso a `18dp–24dp` en barras de navegación y launcher.

---

## 2. Recursos implementados en el APK

| Recurso | Ruta | Descripción |
|---|---|---|
| **Adaptive Launcher Icon** | `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` y `ic_launcher_round.xml` | Icono adaptable Android 8–15 con fondo, frente y capa monocromática. |
| **Fondo adaptable** | `app/src/main/res/drawable/ic_launcher_background.xml` | Superficie oscura `#0B0F14` con halo sutil `#131922`. |
| **Frente adaptable** | `app/src/main/res/drawable/ic_launcher_foreground.xml` | Isotipo centrado dentro de la zona segura `66×66` de `108×108`. |
| **Capa Monocromática (Android 13+)** | `app/src/main/res/drawable/ic_launcher_monochrome.xml` | Compatible con iconos temáticos Material You. |
| **Brand Mark escalable** | `app/src/main/res/drawable/ic_cl_brand_mark.xml` | Uso en `CamLibreToolbar` y Splash Screen API 31+. |
| **Splash Screen** | `res/drawable/bg_splash_screen.xml` + `res/values-v31/styles.xml` | Arranque limpio en Android 8–11 y nativo `windowSplashScreen*` en Android 12–15. |
| **Suite de 19 iconos vectoriales** | `app/src/main/res/drawable/ic_cl_*.xml` | Trazos geométricos uniformes `1.9dp–2.1dp` con terminaciones redondeadas. |

---

## 3. Dirección estética

- Superficies sobrias inspiradas en claridad operativa (sin degradados estridentes, sin neón, sin sombras exageradas ni tarjetas recargadas).
- Jerarquía visual clara: el video y los estados reales tienen prioridad absoluta; los detalles técnicos viven en **Diagnóstico** y **Ajustes**, no en la pantalla principal.
