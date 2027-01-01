# CamLibre — Mission 01 Security Report (Fase N)

**Versión auditada:** `v1.1.0` (`versionCode=3`)  
**Alcance:** Preservación de garantías de Mission 00 + nueva superficie de ataque introducida por ONVIF 1.0, RTSPS/TLS, IPv6, HTTP Digest, Smart Discovery y Smart Onboarding.

---

## 1. Resumen de postura de seguridad

- **Hallazgos P0 abiertos:** `0`
- **Hallazgos P1 abiertos:** `0`
- **Secretos o claves privadas en Git:** `0` (verificado por `scripts/run-qa.sh` y GitHub Actions CI)
- **Telemetría / rastreadores / publicidad / SDKs de terceros:** `0`

---

## 2. Revisión por superficie de ataque

| Dominio | Control implementado | Verificación | Estado |
|---|---|---|---|
| **Almacenamiento de credenciales & Android Keystore** | AES-256-GCM con IV aleatorio de 96 bits (`SecureCredentialCipher`), migración lossless desde `v1.0.0`, preservación de perfiles si Keystore falla temporalmente (`CameraStore`). | `testAesGcmRoundTripAndTamperDetection`, `testLegacyPlaintextMigration`, `testKeystoreErrorPreservesStoredProfiles`, `testSmartOnboardingAndV100ProfileMigration` | **Verificado (JVM)** |
| **Sanitización de URLs, logs y diagnósticos** | `UrlSanitizer` elimina credenciales embebidas en `streamUrl`, `secondaryStreamUrl`, `snapshotUrl` y `onvifEndpoint`; `SessionDiagnostics.buildSanitizedReport` redacta contraseñas y tokens `Basic`/`Digest`. | `testUrlSanitizerAndDiagnosticRedaction` | **Verificado** |
| **XML / SOAP (ONVIF)** | `OnvifXmlSecurity`: bloqueo previo de `<!DOCTYPE` y `<!ENTITY`, `FEATURE_SECURE_PROCESSING`, desactivación de entidades externas/DTD, tope de **512 KB**, tope de profundidad **32**, `ErrorHandler` estricto. | `testOnvifXmlSecurityXxeDtdSizeDepth` | **Verificado** |
| **Validación de Endpoints ONVIF & SSRF** | `OnvifClient.isAuthorizedEndpoint()` exige coincidencia de esquema (`http`/`https`) y host exacto con el dispositivo autorizado para `XAddr` (Media/PTZ), `StreamUri`, `SnapshotUri` y `WS-Discovery ProbeMatch`. | `testOnvifUntrustedXAddrAndExternalEndpointBlocked` | **Verificado** |
| **TLS / Certificados (ONVIF HTTPS, RTSPS, HTTPS MJPEG)** | Usa `SSLSocketFactory` / `HttpsURLConnection` estándar del sistema con verificación de hostname (`HTTPS` en RTSPS). Nunca instala `TrustManager` permisivo ni `HostnameVerifier` vacío. | `testUntrustedTlsCertificatesRejectedEverywhere` | **Verificado contra servidor TLS autofirmado real** |
| **HTTP y Redirecciones** | `setInstanceFollowRedirects(false)` en `OnvifClient` y `MjpegClient`; `MjpegClient.isRedirectSafe()` bloquea redirecciones cross-host y degradaciones `HTTPS -> HTTP`. | `testMjpegBoundsAndRedirectPolicy`, `testMockHttpCrossHostRedirectBlocked`, `testMjpegAdapterProbeDigestAndRedirectProtection` | **Verificado** |
| **Autenticación y Anti-Fuerza Bruta** | Cero intentos automáticos de contraseñas predeterminadas. Detención permanente ante `401`, SOAP `NotAuthorized` o V380 `1012`. `CameraConnectionManager` **nunca** cambia de protocolo ante `AUTH_FAILED`. | `testMockRtspServer401StopsImmediately`, `testMockV380ServerWrongPassword1012Stops`, `testOnvifDigestAndWsSecurityAuth`, `testConnectionStateMachineAndNoFallbackOnAuthFailed` | **Verificado** |
| **Parsers binarios (RTP, V380, Annex-B, G.711, ADPCM)** | Límites estrictos en headers (`64`), líneas (`8 KB`), SDP (`128 KB`), FU-A (`4 MB`), MJPEG (`4 MB`, `4096 px`), G.711 (`16 KB`), ADPCM. | `testRtpDepacketizerMemoryCap`, `testMjpegBoundedStreamLimit`, `testAdpcmAudioBounds`, `testRtspPacketLossRecoveryAndResolutionChange` | **Verificado** |
| **Permisos Android, Backups y Componentes Exportados** | Solo 5 permisos de red/wakelock (`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `WAKE_LOCK`); `allowBackup="false"`, `dataExtractionRules` y `fullBackupContent` excluyendo credenciales; solo `MainActivity` exportada como launcher (`StreamActivity` `exported="false"`). | `aapt2 dump badging` + revisión de `AndroidManifest.xml` | **Verificado** |
| **Firma del APK** | Separación estricta `--mode debug` vs `--mode release`; `release` exige variables de entorno y jamás regenera un keystore faltante; firma verificada con `apksigner` v2+v3. | `QA 1/5`, `QA 3/5`, `apksigner verify` | **Verificado** |

---

## 3. Advertencias de seguridad transparentes (protocolos heredados)

- **Protocolos LAN sin cifrado (`V380`, `RTSP`, `ONVIF HTTP`, `HTTP MJPEG`):** Transmiten video/comandos en texto plano dentro de la red Wi-Fi local. CamLibre prioriza automáticamente `RTSPS` y `HTTPS` cuando el dispositivo los soporta, restringe el descubrimiento a subredes privadas RFC 1918 y advierte claramente sobre las limitaciones de protocolos heredados.
- **Compatibilidad TLS con cámaras con certificado autofirmado:** Por diseño seguro, CamLibre bloquea certificados no confiables (`CERTIFICATE_ERROR`). Un mecanismo explícito de confianza de certificado (TOFU / pinning opt-in con huella SHA-256 visible al usuario) queda propuesto para futuras misiones.
