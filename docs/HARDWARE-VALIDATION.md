# CamLibre — Hardware Validation Kit 2.0 (Fase T — v1.3.0)

Guía práctica y gratuita (USD 0) para validar CamLibre `v1.3.0` directamente en tu teléfono Android (API 26–35) y en tus cámaras físicas autorizadas (incluyendo **KEUB GXF-59**, cámaras ONVIF, RTSP, V380 y HTTP/MJPEG).

> **Privacidad:** Todas las pruebas son 100% locales en tu red Wi-Fi. La exportación diagnóstica en **Ajustes → Exportar informe de Validación Hardware** excluye contraseñas, tokens, URLs con secretos e imágenes privadas y requiere acción explícita del usuario.

---

## 1. Instalación segura, actualización y verificación de firma

### Opción A — Script ADB automatizado (recomendado si tenés PC con USB)

```bash
chmod +x scripts/android-runtime-validate.sh
./scripts/android-runtime-validate.sh build/apk/CamLibre-v1.3.0-release.apk
```

### Opción B — Instalación manual en el teléfono

1. Verificar el SHA-256 del APK antes de instalar:
   - `CamLibre-v1.3.0-release.apk`: `74c102cb82c81efc77cf68174c1f918b1c40cf0d6d70a19b11ec9d2b49cf77cd`
2. Verificar certificado de firma preservado (`CN=CamLibre, L=Buenos Aires, C=AR`):
   - SHA-256 del certificado: `62c0a8caf6e5c7e6c0e4046d7943a31b1ba5d7522bd679bd2638474f19e6afdc`
3. Si ya tenés instalada `v1.0.0`, `v1.0.1`, `v1.1.0` o `v1.2.0` firmada con esta clave, instalá encima sin desinstalar para verificar actualización in-place y preservación de perfiles cifrados AES-256-GCM.

---

## 2. Checklist de validación física (marcar PASS / FAIL / N/A)

### A. Arranque, UI, Migración y Seguridad
- [ ] Arranque limpio sin crash en Android 8–15; Splash Screen nativo y 4 pestañas visibles (`Cámaras | Monitoreo | Grabaciones | Ajustes`).
- [ ] Perfiles previos migrados sin pérdida ni exposición de contraseñas.
- [ ] Modo Oscuro, Modo Claro y Tema del Sistema legibles; idioma Español (AR) e Inglés verificados.
- [ ] Bloqueo de aplicación (`Ajustes → Bloqueo de aplicación`) + pantalla negra en Recientes (`FLAG_SECURE`).

### B. Cámara física KEUB GXF-59 (V380 / RTSP / ONVIF) y otras cámaras autorizadas
- [ ] **Descubrimiento local autorizado:** Confirmar consentimiento de red Wi-Fi, detectar dispositivo y validar nivel de confianza (sin confundir puerto abierto con cámara confirmada).
- [ ] **V380 (KEUB GXF-59):** Autenticación con credenciales autorizadas, reproducción de video, cambio HD/SD, audio, PTZ (si aplica) y control de luz. Si responde con firmware cifrado propietario (`0x9C`), confirmar mensaje claro y probar habilitación RTSP oficial (`ceshi.ini` en SD).
- [ ] **ONVIF (si hay hardware compatible):** `GetDeviceInformation`, `GetProfiles`, `GetStreamUri` (sin adivinar rutas), `GetSnapshotUri`, PTZ `ContinuousMove` + `Stop` garantizado al soltar.
- [ ] **RTSP / RTSPS:** Reproducción H.264/H.265, autenticación Basic/Digest y rechazo inmediato sin reintento infinito ante contraseña errónea.
- [ ] **HTTP / MJPEG (ej. ESP32-CAM):** Stream multipart o snapshot JPEG estable sin crecimiento de RAM.

### C. Centro de Comando Multicámara & Smart Resource Manager (Nuevo en v1.3.0)
- [ ] Abrir **Ajustes → Perfil de capacidades del dispositivo** y anotar clasificación real (`LIMITED`/`STANDARD`/`ADVANCED`/`HIGH_PERFORMANCE`) y decodificadores HW reportados.
- [ ] Abrir pestaña **Monitoreo** y crear un grupo personalizado (ej. *Casa*); verificar que borrar un grupo **no** borra las cámaras guardadas.
- [ ] Probar distribuciones `1`, `2`, `4`, `6`, `9` y `16` en orientación vertical y horizontal.
- [ ] Confirmar que las posiciones excedentes del presupuesto muestran **Limitada por recursos** (nunca `LIVE` falso).
- [ ] Confirmar **Audio selectivo:** todas las cámaras inician silenciadas; activar audio de Cámara A y luego Cámara B silencia automáticamente Cámara A (nunca se mezclan).
- [ ] Tocar una cámara para entrar en **Focus Mode** (`StreamActivity`), usar botones `◀` / `▶` para cambiar entre cámaras del grupo sin conexiones duplicadas, y volver conservando la distribución.
- [ ] Probar perfiles operativos en Ajustes (`Automático`, `Ahorro máximo`, `Equilibrado`, `Alto rendimiento`, `Personalizado`).

### D. Capturas, Grabaciones, Resiliencia y Estabilidad Prolongada
- [ ] Captura fotográfica y grabación manual MP4 (individual y desde cuadrícula); verificar reproducción del MP4 resultante en la pestaña **Grabaciones** y aviso claro si la grabación es solo video.
- [ ] Rotación de pantalla, bloqueo/desbloqueo de pantalla, paso a segundo plano (confirmar pausa de streams) y retorno.
- [ ] Desconexión momentánea de Wi-Fi y reconexión automática controlada.
- [ ] Prueba prolongada de **15, 30 y 60 minutos** en monitoreo simultáneo: registrar consumo de batería (%), temperatura del teléfono y respuesta de la protección térmica.

---

## 3. Exportación de resultados sanitizados

1. En el teléfono, ir a **Ajustes → Exportar informe de Validación Hardware**.
2. Revisar el texto en pantalla (verificar que solo contiene modelo, versión Android, versión CamLibre `1.3.0`, capacidades `MediaCodec`, clasificación, perfil operativo y métricas sanitizadas, **sin contraseñas ni tokens**).
3. Tocar **Copiar informe** o **Compartir informe** para guardar tus resultados localmente y adjuntarlos en la revisión del PR #4.
