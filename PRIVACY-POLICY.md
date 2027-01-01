# Política de Privacidad — CamLibre v2.0.0 RC

**Última actualización:** v2.0.0 RC  
**Modelo de privacidad:** 100 % Local-First · Cero servidores obligatorios · Cero telemetría · Cero publicidad.

---

## 1. Datos que CamLibre NO recopila ni transmite

CamLibre **no** recopila, almacena en la nube, vende ni comparte con terceros:

- Imágenes, transmisiones de video, capturas o grabaciones MP4.
- Credenciales de cámaras (usuarios, contraseñas, URLs o tokens).
- Datos biométricos, reconocimiento facial ni identificadores personales.
- Telemetría de uso, analíticas, identificadores publicitarios ni reportes de fallos automáticos.
- Ubicación GPS precisa (`ACCESS_FINE_LOCATION` no es solicitado).

---

## 2. Datos almacenados exclusivamente en tu dispositivo

Toda la información permanece bajo tu control local:

- **Perfiles y credenciales de cámaras**: las contraseñas se cifran en reposo con **AES-256-GCM** mediante **Android Keystore** (`CameraStore` / `CredentialCipher`). El respaldo automático de Android en la nube está deshabilitado (`android:allowBackup="false"`).
- **Índice de grabaciones (SQLite)**: metadatos locales de sesiones, segmentos, programaciones y eventos de movimiento.
- **Grabaciones MP4 y capturas**: guardadas en el almacenamiento privado de la app o exportadas explícitamente por el usuario a `MediaStore`. Los archivos multimedia individuales **no** están cifrados de forma independiente por CamLibre (se apoyan en el cifrado nativo de disco de Android y el almacenamiento privado de la aplicación).
- **Respaldos de configuración exportados**: cifrados con `PBKDF2WithHmacSHA256` (100.000 iteraciones) + `AES-256-GCM` mediante una contraseña elegida por el usuario; nunca incluyen grabaciones.

---

## 3. Permisos de Android utilizados y su propósito

| Permiso | Propósito real |
|---|---|
| `INTERNET` | Comunicación directa con cámaras IP/Wi-Fi locales o endpoints autorizados por el usuario. |
| `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` | Detectar interfaz Wi-Fi local, cambios de red, VPN activa y ahorro de datos móviles. |
| `CHANGE_WIFI_MULTICAST_STATE` | Descubrimiento local estándar WS-Discovery (ONVIF) dentro de la LAN autorizada. |
| `WAKE_LOCK` | Evitar suspensión del procesador durante reproducción activa o grabación NVR autorizada. |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` | Mantener grabaciones autorizadas con notificación persistente visible. |
| `POST_NOTIFICATIONS` | Mostrar notificación persistente de grabación y alertas locales de movimiento configuradas. |

CamLibre **no** solicita `MANAGE_EXTERNAL_STORAGE`, `RECORD_AUDIO`, `CAMERA` ni `ACCESS_FINE_LOCATION`.

---

## 4. Transparencia en protocolos y grabaciones

- La grabación continua, la grabación programada, la grabación de audio, la retención automática y el acceso remoto están **desactivados por defecto** y requieren activación explícita del usuario.
- Los protocolos heredados sin cifrado (RTSP/HTTP/V380 en texto plano) transmiten video y tráfico por la red local sin TLS; CamLibre advierte claramente cuando se intenta usar tráfico sin cifrado fuera de la LAN y recomienda VPN privada.
