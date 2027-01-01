# CamLibre — Device Compatibility Registry (21 Familias Evaluadas)

**Implementación en código:** `com.camlibre.app.compatibility.CameraCompatibilityRegistry`  
**Versión:** `v1.1.0`  
**Política de veracidad:** Ninguna familia se marca como `VERIFIED_HARDWARE` sin prueba física documentada. No se asume que todos los modelos de una misma marca expongan los mismos protocolos ni se inventan rutas RTSP.

---

## Niveles de clasificación

| Estado | Significado |
|---|---|
| `VERIFIED_HARDWARE` | Validado en hardware físico real autorizado con evidencia registrada. *(0 familias al cierre de Mission 01; pruebas físicas pendientes).* |
| `VERIFIED_SIMULATION` | Protocolo implementado y validado de extremo a extremo contra el **Device Lab** local (servidores simulados). |
| `DOCUMENTED_COMPATIBILITY` | El fabricante documenta soporte oficial ONVIF/RTSP/HTTP estándar compatible con los adaptadores de CamLibre; falta prueba física por modelo. |
| `EXPERIMENTAL` | Soporte condicionado a lotes/modelos específicos que habiliten opcionalmente ONVIF o RTSP oficial. |
| `UNSUPPORTED` | Protocolo propietario cerrado o dependiente de nube sin interfaz local estándar; CamLibre **no** elude cifrado ni autenticación. |
| `UNKNOWN` | Hardware OEM altamente heterogéneo por lote y chipset; imposible clasificar sin inspeccionar la unidad física. |

---

## Registro completo de las 21 familias evaluadas

| # | Familia / Plataforma | Modelos conocidos | Protocolos documentados | Dependencia de nube | Estado v1.1.0 | Prueba física | Fuente técnica |
|---|---|---|---|---|---|---|---|
| 1 | **Cámaras ONVIF Genéricas** | Cámaras IP ONVIF Profile S / T | ONVIF, RTSP, RTSPS | Ninguna (100% LAN) | `VERIFIED_SIMULATION` | Pendiente | ONVIF Core / Media / PTZ WSDL Specs |
| 2 | **V380 / V380 Pro (Macrovideo)** | KEUB GXF-59 y cámaras OEM V380 | V380 LAN (TCP 8800), RTSP (si `ceshi.ini`) | Parcial (pairing inicial) | `VERIFIED_SIMULATION` | Pendiente (`KEUB GXF-59`) | Documentación comunitaria Macrovideo LAN |
| 3 | **TP-Link Tapo** | C100, C110, C200, C210, C220, C310, C320WS (no batería sin hub) | ONVIF, RTSP | Solo alta inicial (requiere Cuenta de Cámara local) | `DOCUMENTED_COMPATIBILITY` | Pendiente | TP-Link FAQ oficial RTSP/ONVIF |
| 4 | **Hikvision** | Series DS-2CD, ColorVu, AcuSense | ONVIF, RTSP, RTSPS | Ninguna para uso LAN | `DOCUMENTED_COMPATIBILITY` | Pendiente | Documentación oficial Hikvision ONVIF/RTSP |
| 5 | **HiLook (Hikvision)** | IPC-B120H, IPC-T220H, IPC-P220 | ONVIF, RTSP | Ninguna para uso LAN | `DOCUMENTED_COMPATIBILITY` | Pendiente | Manuales técnicos HiLook / Hikvision |
| 6 | **Dahua** | Series IPC-HDW, IPC-HFW, WizSense | ONVIF, RTSP, RTSPS | Ninguna para uso LAN | `DOCUMENTED_COMPATIBILITY` | Pendiente | Dahua Wiki & ONVIF/RTSP API |
| 7 | **Imou (Dahua)** | Ranger 2, Cruiser, Bullet 2C (con corriente) | ONVIF, RTSP | Parcial (activación inicial) | `DOCUMENTED_COMPATIBILITY` | Pendiente | Imou Support FAQ RTSP/ONVIF |
| 8 | **Reolink** | RLC-410, RLC-510A, RLC-810A, E1 Pro/Zoom (no modelos solo batería sin Hub) | ONVIF, RTSP, HTTP/MJPEG | Ninguna en LAN | `DOCUMENTED_COMPATIBILITY` | Pendiente | Reolink Support ONVIF/RTSP |
| 9 | **Foscam** | FI98xx, R2, R4, C1, C2, G4 | ONVIF, RTSP, HTTP/MJPEG | Ninguna en LAN | `DOCUMENTED_COMPATIBILITY` | Pendiente | Foscam IPC CGI & ONVIF SDK |
| 10 | **Amcrest** | IP2M-841, IP4M-1041, UltraHD 4K | ONVIF, RTSP, HTTP/MJPEG | Ninguna en LAN | `DOCUMENTED_COMPATIBILITY` | Pendiente | Amcrest ONVIF & RTSP API |
| 11 | **Axis Communications** | Series M, P, Q (VAPIX + ONVIF) | ONVIF, RTSP, RTSPS, HTTPS/MJPEG | Ninguna (100% LAN) | `DOCUMENTED_COMPATIBILITY` | Pendiente | Axis VAPIX & ONVIF official docs |
| 12 | **ESP32-CAM** | AI-Thinker ESP32-CAM, ESP32-S3-EYE (`CameraWebServer`) | HTTP/MJPEG, Snapshots JPEG | Ninguna (100% LAN) | `VERIFIED_SIMULATION` | Pendiente | Espressif `esp32-camera` oficial |
| 13 | **EZVIZ** | C6N, C3W, C1C (modelos seleccionados con RTSP/LAN) | RTSP (solo si habilitado en LAN) | Parcial / Alta (código de verificación en etiqueta) | `EXPERIMENTAL` | Pendiente | EZVIZ Support RTSP/LAN Live View |
| 14 | **Xiaomi (Mi Home / Mijia)** | Mi 360° 1080p / 2K / C200 / C300 (stock firmware) | Ninguno abierto en stock | Alta (nube MiOT/P2P cifrada) | `UNSUPPORTED` | No aplica | Documentación oficial Xiaomi Mi Home |
| 15 | **Tuya / Smart Life** | Cámaras OEM Tuya / Smart Life | ONVIF/RTSP (solo si OEM activó opción ONVIF) | Alta (mayoría solo nube WebRTC/P2P) | `EXPERIMENTAL` | Pendiente | Tuya IPC SDK (ONVIF optional feature) |
| 16 | **Yoosee (Gwell)** | Cámaras OEM Yoosee (varía por lote) | ONVIF/RTSP (solo en lotes con interruptor RTSP) | Parcial / Alta según lote | `EXPERIMENTAL` | Pendiente | Documentación comunitaria Yoosee RTSP |
| 17 | **iCSee / XMEye (Xiongmai)** | Domo/bullet Xiongmai con corriente | ONVIF (puerto 8899/80), RTSP (554) | Parcial (pairing en app; ONVIF local) | `DOCUMENTED_COMPATIBILITY` | Pendiente | Documentación Xiongmai ONVIF/RTSP |
| 18 | **YCC365 / YCC365 Plus** | Cámaras OEM YCC365 Plus | Ninguno estándar documentado | Total (nube propietaria P2P) | `UNSUPPORTED` | No aplica | Análisis público ecosistema YCC365 |
| 19 | **UBox** | Cámaras solares / 4G / batería UBox | Ninguno local (arquitectura sleep/P2P) | Total (nube P2P) | `UNSUPPORTED` | No aplica | Documentación ecosistema UBox |
| 20 | **V720** | Mini cámaras económicas V720 | Protocolo UDP propietario sin estándar | Parcial / Propietario | `UNSUPPORTED` | No aplica | Investigación pública cámaras V720 |
| 21 | **A9 y mini cámaras Wi-Fi OEM** | A9, HDWiFiCamPro, Little Stars, 365Cam, FtyCamPro | Desconocido (solo si expone MJPEG/RTSP) | Variable por lote y chipset | `UNKNOWN` | Pendiente por lote | Documentación comunitaria hardware OEM A9 |

---

## Notas clave para usuarios

- **No hay garantía universal:** Si una cámara usa protocolo propietario cifrado o nube cerrada (Xiaomi stock, YCC365, UBox, V720, firmwares V380 `0x9c`), CamLibre lo informará claramente con un error comprensible en lugar de intentar técnicas invasivas o de evasión.
- **Consulta oficial primero:** En marcas con soporte ONVIF (Tapo, Hikvision, Dahua, Reolink, Amcrest, Axis, Foscam, Imou, iCSee), habilitá primero la cuenta local ONVIF/RTSP en la app o interfaz web oficial del dispositivo y luego usá el asistente **ONVIF** o **Detectar por IP** de CamLibre.
