# CamLibre — MISSION 03 Security & Privacy Report (v1.3.0)

## 1. Superficie de ataque evaluada para monitoreo multicámara (Fase N)

| Control de seguridad / privacidad | Verificación en v1.3.0 | Estado |
|---|---|---|
| Aislamiento de credenciales por cámara | Cada `CameraSession` recibe únicamente su propio `CameraProfile` descifrado en memoria; ninguna cámara puede leer credenciales ni controlar sesiones de otra. | **PASS** |
| Cifrado en reposo AES-256-GCM (Android Keystore) | Preservado sin cambios destructivos en `CameraStore` / `SecureCredentialCipher`. | **PASS** |
| Aislamiento de fallos y cero reintentos ante rechazo de autenticación | `StreamScheduler.isAutoRetryAllowed()` bloquea auto-reintento en `AUTH_FAILED`, `CERTIFICATE_ERROR`, `FIRMWARE_UNSUPPORTED`, `CLOUD_DEPENDENT` y `UNAUTHORIZED_ENDPOINT`. Verificado en suite 08 y suite 14 (lab multiprotocolo con servidor 401). | **PASS** |
| Validación TLS estricta y endpoints LAN autorizados | Preservada en ONVIF, RTSPS y HTTPS/MJPEG; no se aceptan certificados inválidos ni redirecciones cross-host con credenciales. | **PASS** |
| Límites de memoria, decodificadores y DoS local | `ResourceBudgetManager` acota perfil `CUSTOM` al techo crítico del dispositivo; `DecoderPool` pausa cámaras con ≥3 fallos consecutivos de decodificador; `StreamScheduler` escalona inicios y limita concurrencia. | **PASS** |
| Protección contra callbacks obsoletos y condiciones de carrera | `SurfaceRegistry` con números de generación atómicos; `MultiCameraManager` sincronizado con verificación de `managedSessions.get(camId) == session`. | **PASS** |
| Privacidad de vistas previas, App Lock y `FLAG_SECURE` | `MonitoringSectionController` respeta `prefs.isPreviewsEnabled()`; `MainActivity` y `StreamActivity` mantienen `AppLockManager` + `FLAG_SECURE` cuando App Lock está activado. | **PASS** |
| Audio y micrófono | Todas las cámaras inician silenciadas; solo 1 fuente de audio a la vez; **NO** solicita permiso `RECORD_AUDIO` ni activa el micrófono del dispositivo. | **PASS** |
| Permisos Android mínimos | Exactamente los mismos 5 permisos que v1.2.0 (`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `WAKE_LOCK`). Cero permisos nuevos, cero Foreground Services persistentes innecesarios. | **PASS** |
| Sanitización de diagnóstico y Hardware Validation Kit 2.0 | El informe exportable incluye solo modelo, API, capacidades MediaCodec, perfil y métricas/errores sanitizados; excluye contraseñas, tokens, URLs con secretos e imágenes privadas. Requiere acción explícita local del usuario. | **PASS** |
| Cero telemetría / cero publicidad / cero nube obligatoria | 0 SDKs externos, 0 conexiones externas, 0 dependencias de terceros. | **PASS** |
| Firma del APK y secretos en repositorio | Escaneo automático limpio (`0` keystores ni contraseñas en Git). Certificado de release preservado (`62c0a8caf6e5c7e6c0e4046d7943a31b1ba5d7522bd679bd2638474f19e6afdc`). | **PASS** |

## 2. Hallazgos abiertos

- **P0 (Críticos):** `0`
- **P1 (Altos):** `0`
- **P2 (Medios):** `0`
- **Nota de limitación heredada documentada:** Cámaras con protocolos sin cifrado en LAN (RTSP/HTTP/V380 clásico) transmiten video en claro dentro de la red WiFi local; CamLibre informa esta limitación en Ajustes y prioriza RTSPS/HTTPS cuando la cámara lo soporta.
