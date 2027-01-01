# CamLibre — ONVIF Engine 1.0 Specification

**Implementación:** `com.camlibre.app.protocol.onvif` (`OnvifClient`, `OnvifAdapter`, `OnvifAuth`, `OnvifXmlSecurity`)  
**Estado de verificación:** `VERIFIED_SIMULATION` (Device Lab local); **pendiente certificación en hardware físico**.  
**Aviso importante:** Esta documentación describe el subconjunto ONVIF realmente implementado sobre estándares abiertos. CamLibre **no** declara certificación oficial de conformidad ONVIF.

---

## 1. Subconjunto ONVIF implementado

### Descubrimiento (WS-Discovery)
- Probe UDP multicast `239.255.255.250:3702` restringido a interfaces de red privada RFC 1918 activas (`NetworkScanner.findAllActivePrivateLans()`).
- Parseo XML seguro contra XXE en `CameraDiscoveryManager.parseOnvifProbeMatchSafe()`.
- Validación estricta de `XAddrs` contra el host emisor en red privada y deduplicación de dispositivos.
- Cancelación controlada y timeouts acotados.

### Device Management (`http://www.onvif.org/ver10/device/wsdl`)
- `GetSystemDateAndTime` — sincroniza el desfase horario UTC de la cámara para `WS-Security Created`.
- `GetDeviceInformation` — obtiene `Manufacturer`, `Model`, `FirmwareVersion`, `SerialNumber`, `HardwareId`.
- `GetServices` — descubre endpoints reales de Media, PTZ, Events e Imaging.
- `GetCapabilities` — fallback y enriquecimiento de endpoints cuando `GetServices` no está disponible.

### Media Service (`http://www.onvif.org/ver10/media/wsdl`)
- `GetProfiles` — enumera perfiles reales (principal y secundarios), códecs de video (`H264`/`H265`), resolución, FPS, bitrate y audio (`G711`/`PCMA`/`PCMU`).
- `GetStreamUri` — obtiene la URI RTSP/RTSPS oficial de cada perfil sin asumir rutas genéricas.
- `GetSnapshotUri` — obtiene la URI de captura JPEG oficial cuando el dispositivo la expone.

### PTZ Service (`http://www.onvif.org/ver20/ptz/wsdl`)
- `GetStatus` — consulta posición `PanTilt` y `Zoom` y estado de movimiento.
- `ContinuousMove` — movimiento continuo (Pan/Tilt/Zoom) para el pad direccional y zoom.
- `RelativeMove` y `AbsoluteMove` — expuestos en `OnvifClient` para automatización y futuras misiones.
- `Stop` — **garantizado automáticamente** al soltar control PTZ, cancelar o cerrar la sesión (`OnvifAdapter.stop()`).
- `GetPresets` y `GotoPreset` — lista y navega presets guardados de la cámara.

---

## 2. Autenticación y endurecimiento de seguridad

| Control | Implementación | Verificación |
|---|---|---|
| **WS-Security UsernameToken** | `PasswordDigest = Base64(SHA-1(Nonce + CreatedUTC + Password))` con compensación de reloj vía `GetSystemDateAndTime`. | `testOnvifDigestAndWsSecurityAuth` |
| **HTTP Digest (RFC 2617 `qop=auth`) & Basic** | Reintento controlado sobre desafío `401 WWW-Authenticate` con mismo host; rechazo inmediato en segundo `401` (`AUTH_FAILED`). | `testOnvifDigestAndWsSecurityAuth` |
| **Protección XXE / DTD / Billion Laughs** | `OnvifXmlSecurity`: rechaza `<!DOCTYPE` y `<!ENTITY` antes de parsear, deshabilita entidades externas, limita tamaño a **512 KB** y profundidad a **32 niveles**. | `testOnvifXmlSecurityXxeDtdSizeDepth` |
| **Validación de Endpoints (`XAddr` / `StreamUri`)** | `OnvifClient.isAuthorizedEndpoint()` rechaza cualquier `XAddr` o `StreamUri` que apunte a un host diferente al dispositivo autorizado (previene robo de credenciales SSRF/redirección). | `testOnvifUntrustedXAddrAndExternalEndpointBlocked` |
| **TLS / HTTPS Estricto** | Valida certificados contra el almacén de confianza del sistema; nunca desactiva verificación ni acepta certificados autofirmados silenciosamente (`CERTIFICATE_ERROR`). | `testUntrustedTlsCertificatesRejectedEverywhere` |
| **Sin redirecciones HTTP automáticas** | `setInstanceFollowRedirects(false)` en todas las solicitudes SOAP. | Verificado en código y pruebas |

---

## 3. Limitaciones conocidas

- ONVIF Media2 (`ver20/media`) y ONVIF Events PullPoint (suscripciones en vivo) están planificados para futuras misiones; actualmente se detecta presencia de servicio `Events` en capacidades sin abrir suscripciones activas.
- Audio bidireccional (backchannel ONVIF) no está implementado todavía (`twoWayAudio = false`).
- Cámaras con certificados HTTPS autofirmados no instalados en el almacén de confianza del dispositivo Android serán bloqueadas intencionalmente con `CERTIFICATE_ERROR`.
