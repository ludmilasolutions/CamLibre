# CamLibre v1.1.0 — Hardware Validation Kit (Fase L)

**Estado de certificación física:** `PENDIENTE` (este entorno cloud no tiene acceso a red Wi-Fi doméstica ni a la cámara física).  
**Dispositivo objetivo principal:** **KEUB GXF-59 (V380 / V380 Pro)** y otras cámaras IP/Wi-Fi propias o expresamente autorizadas (ONVIF, RTSP/RTSPS, ESP32-CAM).

---

## 1. Preparación e instalación / actualización

1. **Verificá el checksum SHA-256** del APK antes de instalarlo en tu teléfono Android (8.0–15):
   - Para actualizar sobre `v1.0.0` o `v1.0.1` **conservando tus cámaras guardadas**, instalá `CamLibre-v1.1.0-release.apk` (firmado con el mismo certificado SHA-256 `62c0a8caf6e5c7e6c0e4046d7943a31b1ba5d7522bd679bd2638474f19e6afdc`).
   - Para pruebas aisladas de desarrollo, instalá `CamLibre-v1.1.0-debug.apk` (requiere desinstalar una versión firmada con otra clave).
2. Conectá el teléfono Android a la **misma red Wi-Fi 2.4 GHz / LAN local** donde está encendida la cámara autorizada.

---

## 2. Checklist de validación paso a paso (`KEUB GXF-59` y otras cámaras)

Completá cada fila con `OK`, `FAIL` o `N/A` y adjuntá el informe de diagnóstico sanitizado al finalizar:

| # | Prueba | Procedimiento | Resultado esperado | Estado |
|---|---|---|---|---|
| 1 | **Actualización en sitio** | Instalar `v1.1.0-release.apk` sobre `v1.0.0`/`v1.0.1`. | Abre sin reinstalar; **no se pierde ninguna cámara configurada**. | `[ ]` |
| 2 | **Migración cifrada** | Abrir lista de cámaras y editar una cámara previa. | Contraseña se descifra vía Android Keystore sin error. | `[ ]` |
| 3 | **Descubrimiento LAN** | Tocar **Escanear Wi-Fi** y confirmar permiso de red local. | Muestra solo dispositivos de tu subred LAN con insignia de confianza (`Identificada` / `Posible cámara`), sin duplicados. | `[ ]` |
| 4 | **Asistente + Probar conexión** | En el diálogo **Agregar cámara**, ingresar IP/ID/usuario/contraseña (o seleccionar la KEUB GXF-59 descubierta) y pulsar **Probar conexión**. | Reporta éxito con capacidades reales (`Video • Audio • PTZ • Luz • HD/SD`) o error claro (ej. contraseña incorrecta / firmware `0x9c` cifrado). | `[ ]` |
| 5 | **Credenciales incorrectas** | Probar intencionalmente con contraseña errónea. | Muestra "Credenciales incorrectas" de inmediato, sin bucle de reconexión ni cambio silencioso de protocolo. | `[ ]` |
| 6 | **Reproducción en vivo** | Abrir la cámara guardada. | Muestra imagen real en vivo; barra superior refleja protocolo, códec, resolución real, FPS reales y kbps. | `[ ]` |
| 7 | **Capacidades en UI** | Comparar botones visibles en `StreamActivity`. | Solo aparecen controles soportados (ej. en MJPEG no aparece PTZ ni grabar MP4; en ONVIF con PTZ aparecen flechas, Zoom y Presets). | `[ ]` |
| 8 | **Calidad HD / SD** | Alternar botón `HD` / `SD` (si está soportado). | Cambia resolución/stream sin congelar el decodificador. | `[ ]` |
| 9 | **Audio** | Activar botón de audio (V380 ADPCM o RTSP/ONVIF G.711). | Audio inteligible sin saturación; silenciar detiene salida. | `[ ]` |
| 10 | **PTZ y parada segura** | Mover arriba/abajo/izquierda/derecha (y presets en ONVIF) y soltar o cerrar reproductor. | La cámara se mueve y **se detiene inmediatamente** al soltar o salir. | `[ ]` |
| 11 | **Captura de foto** | Pulsar botón **Foto**. | Guarda JPEG válido visible en la galería (`Pictures/CamLibre`). | `[ ]` |
| 12 | **Grabación MP4** | Grabar 15–30 s y detener; repetir cerrando la app en medio de una grabación. | Archivo `.mp4` reproducible en galería (`Movies/CamLibre`), sin archivos corruptos ni pérdida al cerrar; avisa claramente si es solo video. | `[ ]` |
| 13 | **Desconexión y reconexión** | Desenchufar/apagar la cámara 15 s y volver a encenderla. | Pasa a `Reconectando` con backoff y retoma video automáticamente al volver. | `[ ]` |
| 14 | **Cambio de Wi-Fi** | Cambiar de red Wi-Fi o desconectar Wi-Fi y reconectar. | Cancela sockets limpios y vuelve a conectar sin crashear. | `[ ]` |
| 15 | **Bloqueo / desbloqueo y rotación** | Bloquear pantalla 30 s, desbloquear y girar teléfono vertical/horizontal. | En segundo plano libera la conexión; al volver retoma sin pantalla negra ni fugas. | `[ ]` |
| 16 | **Estabilidad prolongada (30 min)** | Dejar reproduciendo 30 minutos continuos. | Registrar % de batería consumido, temperatura subjetiva del teléfono y estabilidad de FPS/RAM. | `[ ]` |

---

## 3. Exportación de diagnóstico sanitizado (sin contraseñas)

CamLibre incluye un botón **Diag** en la pantalla del reproductor (`StreamActivity`) que genera un informe local mediante `SessionDiagnostics.buildSanitizedReport(...)`:

1. Abrí la cámara en vivo (o tras reproducir un error).
2. Tocá el botón **Diag** en la barra superior.
3. Tocá **Copiar diagnóstico** (o **Compartir**).
4. **Garantía de privacidad:** El informe excluye automáticamente contraseñas, tokens `Basic`/`Digest`, credenciales embebidas en URLs y secretos del perfil. Aun así, verificá el texto pegado antes de compartirlo públicamente.

### Plantilla de reporte de validación física

```text
Modelo físico probado: [ej. KEUB GXF-59 / Tapo C200 / ESP32-CAM]
Firmware reportado:    [ej. 2.1.4 / desconocido]
Teléfono y Android:    [ej. Samsung A54 / Android 14]
Versión APK:           CamLibre v1.1.0 (versionCode 3)
Protocolo usado:       [ONVIF / RTSPS / RTSP / V380 / MJPEG]
Resultado checklist:   [ej. 16/16 OK, o detallar ítems fallidos]
Batería / Temp (30m):  [ej. -7% batería, temperatura normal]
Diagnóstico sanitizado:
<pegar salida del botón Diag>
```
