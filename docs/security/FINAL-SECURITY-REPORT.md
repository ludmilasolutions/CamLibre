# CamLibre — Final Security Report (`v2.0.0 RC`)

## 1. Resumen de postura de seguridad

CamLibre v2.0.0 RC aplica el principio de **Security & Privacy by Design** sin dependencias de nube ni telemetría externa.

| Área de seguridad | Control implementado | Estado de verificación |
|---|---|---|
| Credenciales en reposo | Cifrado autenticado **AES-256-GCM** respaldado por Android Keystore (`CredentialCipher` / `CameraStore`); migración sin pérdida desde texto plano v1.0.0 | `UNIT_TEST_VERIFIED` (`HARDWARE_REQUIRED` para TEE/StrongBox) |
| Respaldo de configuración | **PBKDF2WithHmacSHA256** (100.000 iteraciones, salt 16 B) + **AES-256-GCM** (IV 12 B, tag 128 bits); sin contraseñas en texto plano ni grabaciones privadas | `UNIT_TEST_VERIFIED` (`Mission06RemoteAccessTests`) |
| Validación TLS / RTSPS / HTTPS | Validación estricta de certificados con `SSLSocketFactory` estándar; rechazo determinista de certificados autofirmados/no confiables | `INTEGRATION_VERIFIED` (`MockUntrustedTlsServer`) |
| Protección XXE (ONVIF XML) | Entidades externas y DTD deshabilitadas; límites estrictos de tamaño y profundidad XML | `UNIT_TEST_VERIFIED` (`Mission01EngineTests`) |
| Sanitización de logs y diagnósticos | Redacción automática de contraseñas, tokens Basic/Digest y credenciales embebidas en URLs (`UrlSanitizer`, `SessionDiagnostics`) | `UNIT_TEST_VERIFIED` (`ProtocolUnitTests`) |
| Superficie Android (`AndroidManifest.xml`) | `android:allowBackup="false"`, `network_security_config`, un único componente exportado (`MainActivity`), `ForegroundRecordingService` y `FileProvider` no exportados, sin `MANAGE_EXTERNAL_STORAGE`, `RECORD_AUDIO`, `CAMERA` ni `ACCESS_FINE_LOCATION` | `STATIC_VERIFIED` (`Mission04NvrTests`, `Mission07ReleaseCertTests`) |
| Prevención de Path Traversal | Validación canónica de rutas en `StorageBudgetManager` y `RecordingExportManager` | `UNIT_TEST_VERIFIED` (`Mission04NvrTests`) |
| Firma de APK y gestión de secretos | Separación debug/release en `build.sh`; prohibición de claves versionadas; rechazo de builds release sin variables de entorno explícitas; certificado original preservado | `STATIC_VERIFIED` (`scripts/run-qa.sh` QA 1/5 & QA 3/5) |
| Privacidad biométrica y de red | Cero reconocimiento facial/biométrico (`supportsBiometricIdentification() == false`), cero UPnP/apertura de puertos, cero fuerza bruta, acceso remoto y grabación automática desactivados por defecto | `UNIT_TEST_VERIFIED` (`Mission05LocalAiTests`, `Mission06RemoteAccessTests`) |

---

## 2. Diferenciación honesta de cifrado

- **Credenciales de cámaras:** cifradas individualmente por CamLibre con **AES-256-GCM** (Android Keystore).
- **Respaldo exportado de configuración:** cifrado con **PBKDF2WithHmacSHA256 + AES-256-GCM**.
- **Archivos MP4 y capturas locales:** almacenados en almacenamiento privado de la app o exportados a `MediaStore`; **no** utilizan cifrado individual por archivo de CamLibre, sino el cifrado nativo de almacenamiento del sistema operativo Android (FBE).
- **Protocolos heredados sin cifrado (RTSP/HTTP/V380):** no ofrecen cifrado de transporte nativo; CamLibre advierte claramente cuando se utilizan fuera de la LAN y recomienda túnel VPN privado.
