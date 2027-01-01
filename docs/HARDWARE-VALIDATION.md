# CamLibre v1.2.0 — Hardware & Visual Validation Kit

**Estado de certificación física y visual real:** `PENDIENTE` (la VM cloud no dispone de `/dev/kvm`, emulador Android ni acceso físico a Wi-Fi doméstica o cámaras reales).  
**Dispositivo objetivo principal:** **KEUB GXF-59 (V380 / V380 Pro)** y otras cámaras IP/Wi-Fi propias o expresamente autorizadas (ONVIF, RTSP/RTSPS, ESP32-CAM).

---

## 1. Instalación y actualización sin pérdidas

1. Para actualizar sobre `v1.0.0`, `v1.0.1` o `v1.1.0` **conservando tus cámaras y credenciales cifradas**, instalá `CamLibre-v1.2.0-release.apk` (certificado SHA-256 `62c0a8caf6e5c7e6c0e4046d7943a31b1ba5d7522bd679bd2638474f19e6afdc`, idéntico al original).
2. Verificá el checksum SHA-256 antes de instalar.
3. Conectá tu teléfono Android (8.0–15) a la misma red Wi-Fi local que tu cámara.

---

## 2. Checklist funcional y visual en hardware físico (20 pruebas)

| # | Área | Prueba | Resultado esperado | Estado |
|---|---|---|---|---|
| 1 | **Actualización** | Instalar `v1.2.0-release.apk` sobre versión previa. | Preserva todas las cámaras y credenciales cifradas AES-256-GCM. | `[ ]` |
| 2 | **Branding / Splash** | Ver icono en launcher (incluido temático Android 13+) y abrir app. | Isotipo Optical Aperture Shield nítido y splash screen limpio. | `[ ]` |
| 3 | **Temas & Idioma** | Cambiar tema **Oscuro / Claro / Sistema** en Ajustes y probar idioma ES-AR / EN. | Contraste legible en todas las pantallas; 0 textos sin traducir. | `[ ]` |
| 4 | **Mis Cámaras** | Probar búsqueda, favoritas, filtro por ubicación, ordenamiento y vista Tarjetas/Compacta. | Sin retrasos; miniaturas etiquetadas *"Última imagen disponible"*, nunca *"EN VIVO"* falso. | `[ ]` |
| 5 | **Onboarding 6 pasos** | Agregar `KEUB GXF-59` (o cámara ONVIF/RTSP) usando el asistente de 6 pasos. | Progreso real en descubrimiento, etapas reales en prueba, guardado cifrado. | `[ ]` |
| 6 | **Credenciales erróneas** | Probar contraseña incorrecta intencionalmente. | Error claro en 3 partes, sin reintentos automáticos ni cambio de protocolo. | `[ ]` |
| 7 | **Reproductor + Gestos** | Abrir video en vivo; probar toque simple (HUD), doble toque (2×), pinch-to-zoom y pan. | Imagen sin deformar; insignia *"Digital 2.0x • Restaurar"* clara; LIVE solo con frame real. | `[ ]` |
| 8 | **Play/Pause & Calidad** | Pausar/reanudar y cambiar HD/SD (si soportado). | Detiene y retoma transmisión limpiamente sin congelar. | `[ ]` |
| 9 | **Audio** | Activar/silenciar audio (inicia silenciado por defecto). | Audio inteligible (V380 ADPCM o RTSP/ONVIF G.711). | `[ ]` |
| 10 | **Centro PTZ** | Mover flechas, probar Zoom óptico / Presets (ONVIF) y soltar o cerrar reproductor. | Envía `PTZ:Stop` inmediatamente al soltar, cancelar o salir. | `[ ]` |
| 11 | **Foto y Grabación MP4** | Capturar foto y grabar MP4 20 s (observar cronómetro `● REC mm:ss`). | Aparece en pestaña **Grabaciones** con miniatura real, fecha, duración y tamaño. | `[ ]` |
| 12 | **Gestor Grabaciones** | Filtrar Videos/Fotos, abrir, compartir y eliminar un archivo de prueba. | Confirma antes de borrar y jamás toca archivos fuera de CamLibre. | `[ ]` |
| 13 | **Privacidad Previews** | Desactivar *"Mostrar vistas previas"* en Ajustes. | Borra caché local y oculta miniaturas en Mis Cámaras. | `[ ]` |
| 14 | **App Lock & Recientes** | Activar bloqueo con huella/PIN en Ajustes, minimizar y abrir Recientes. | Recientes protegido (`FLAG_SECURE`) y pide desbloqueo al volver. | `[ ]` |
| 15 | **Accesibilidad** | Activar TalkBack, fuente grande (150–200%) y *Animaciones reducidas*. | Todos los controles anunciados con claridad, sin solapamientos ni recortes. | `[ ]` |
| 16 | **Rotación & Edge-to-Edge** | Girar teléfono vertical/horizontal en Home y Reproductor (Android 15). | Respeta barras del sistema y notch; no pierde la pestaña activa. | `[ ]` |
| 17 | **Cortes y Wi-Fi** | Apagar cámara 15 s o cambiar de Wi-Fi y reconectar. | Reconecta limpiamente con backoff sin sesiones duplicadas. | `[ ]` |
| 18 | **Bloqueo pantalla** | Bloquear teléfono 30 s durante reproducción y desbloquear. | Libera conexión en segundo plano y retoma al volver. | `[ ]` |
| 19 | **Estabilidad 30 min** | Reproducción continua 30 min; registrar batería, temperatura y RAM. | Sin fugas ni cierres inesperados. | `[ ]` |
| 20 | **Capturas Visual QA** | Guardar capturas reales en `docs/screenshots/mission-02/` según `docs/design/VISUAL-QA.md`. | Evidencia real de UI en dispositivo. | `[ ]` |

---

## 3. Exportación de diagnóstico sanitizado (sin contraseñas)
Desde **Ajustes → Exportar informe diagnóstico sanitizado** o el botón **Diag** en el reproductor, copiá o compartí el reporte (excluye automáticamente contraseñas, tokens `Basic`/`Digest` y credenciales en URLs).
