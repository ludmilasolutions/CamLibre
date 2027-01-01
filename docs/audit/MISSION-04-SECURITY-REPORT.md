# CamLibre — MISSION 04 Security & Privacy Report (Fase W — v1.4.0)

## 1. Matriz de verificación de seguridad del Motor NVR

| Control | Implementación en v1.4.0 | Estado |
|---|---|---|
| Credenciales de cámaras | Cifrado **Android Keystore AES-256-GCM** preservado; **0 contraseñas** en `camlibre_nvr_index.db` ni en reportes Kit 3.0 | **PASS** |
| Privacidad de almacenamiento de grabaciones | Almacenadas en almacenamiento privado/acotado de la app (`getExternalFilesDir(MOVIES)/CamLibre/nvr_segments`), excluido de backups (`allowBackup="false"`). **Nota honesta:** CamLibre no aplica una capa adicional de cifrado de video por archivo sobre el cifrado nativo de almacenamiento de Android (FBE) para preservar compatibilidad directa con `MediaPlayer`/`MediaMuxer` y recuperación segura; no se afirma cifrado adicional inexistente. | **PASS** |
| Protección contra Path Traversal y URIs inseguros | `StorageBudgetManager.isPathInsideDirectory()` usa `getCanonicalPath()`; `isSafeLocalUri()` bloquea `..` y esquemas remotos; `RecordingExportManager` rechaza `/` y `..`. | **PASS** |
| `CamLibreFileProvider` seguro | `exported="false"`, `grantUriPermissions="true"`, estrictamente solo lectura (`SecurityException` ante modo `"w"`), limitado a prefijo `CamLibre_` dentro de `segments/` o `exports/`. | **PASS** |
| Prevención de inyección SQL | `RecordingIndexRepository` usa exclusivamente consultas parametrizadas (`?`) sobre `SQLiteDatabase`. Verificado en suite 08. | **PASS** |
| Permisos Android mínimos | Solo se agregan `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` y `POST_NOTIFICATIONS` para el servicio de grabación visible. **Cero** `MANAGE_EXTERNAL_STORAGE`, **cero** `RECORD_AUDIO`, **cero** `SCHEDULE_EXACT_ALARM`, **cero** `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`. | **PASS** |
| Privacidad de audio y grabaciones ocultas | Audio en grabaciones **desactivado por defecto** (`recordAudio = false`); grabación continua **desactivada por defecto**; `ForegroundRecordingService` siempre visible con botón *Detener todo* y `START_NOT_STICKY`. | **PASS** |
| Protección contra pérdida o borrado ajeno | Opt-in explícito para retención, confirmación reforzada para archivos protegidos, verificación `isPathInsideDirectory` + prefijo `CamLibre_`, y preservación de temporales ante cualquier fallo de finalización. | **PASS** |
| Prohibición de biometría / IA engañosa | `Mission05Contracts.FrameAnalysisProvider.supportsBiometricIdentification()` devuelve `false`; sin reconocimiento facial ni detectores ficticios. | **PASS** |
| App Lock y `FLAG_SECURE` | `PlaybackActivity` aplica `AppLockManager.applyRecentsPrivacyFlag(this, prefs.isAppLockEnabled())`. | **PASS** |
| Secretos y firma | 0 claves/contraseñas en Git; certificado original preservado (`62c0a8caf6e5c7e6c0e4046d7943a31b1ba5d7522bd679bd2638474f19e6afdc`). | **PASS** |

## 2. Hallazgos abiertos

- **P0:** `0` | **P1:** `0` | **P2:** `0`.
