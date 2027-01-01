# CamLibre — Mission 02 UI Security & Privacy Report (Fase P)

**Versión auditada:** `v1.2.0` (`versionCode=4`)  
**Hallazgos P0/P1 abiertos:** `0` | **SDKs de analítica / publicidad / rastreo:** `0`

---

## 1. Controles verificados en la nueva interfaz

| Control de seguridad / privacidad | Implementación | Verificación |
|---|---|---|
| **Contraseñas ocultas por defecto** | `OnboardingActivity` Paso 3 usa `TYPE_TEXT_VARIATION_PASSWORD` con botón explícito Mostrar/Ocultar. | Revisión + código |
| **Cero credenciales en subtítulos, búsqueda y mensajes** | `CameraOrganizer.matchesQuerySafe()` nunca inspecciona `password`; `CameraProfile.getSubtitle()` y `CameraError` sanitizan vía `UrlSanitizer`. | `testCameraOrganizerSearchFavoritesLocationsPrivacy`, `testErrorTaxonomyGuidanceAndNoAuthAutoRetry` |
| **Cifrado AES-256-GCM y migración preservados** | `CameraStore` mantiene cifrado en Android Keystore y migración lossless `v1.0.0 -> v1.2.0`; `allowBackup="false"` intacto. | `testCameraProfileV120MigrationAndLosslessBackwardCompat` + Mission 00 tests |
| **Privacidad en pantalla Recientes (`FLAG_SECURE`)** | `AppLockManager.applyRecentsPrivacyFlag()` aplica `WindowManager.LayoutParams.FLAG_SECURE` en `MainActivity`, `OnboardingActivity` y `StreamActivity` cuando App Lock está activo. | Revisión + código |
| **Bloqueo nativo con recuperación segura** | `AppLockManager` utiliza `BiometricPrompt` (API 30+ `BIOMETRIC_STRONG | WEAK | DEVICE_CREDENTIAL`) y `KeyguardManager.createConfirmDeviceCredentialIntent` (API 26–29), garantizando recuperación vía PIN/patrón/contraseña del dispositivo. | Revisión + código |
| **Privacidad de vistas previas locales** | `PreviewCacheManager` guarda miniaturas en caché interna acotada (`<= 256 KB`/cámara, `<= 16 MB` total), sanitiza IDs contra path traversal y borra toda la caché al desactivar "Mostrar vistas previas". | `testPreviewCacheBoundsQuotaAndPrivacyCleanup` |
| **Guardia de borrado seguro en Grabaciones** | `RecordingsRepository.isOwnedByCamLibre()` exige prefijo `CamLibre_`, extensión `.mp4`/`.jpg` y carpeta `/CamLibre/`, más diálogo de confirmación antes de borrar. | `testRecordingsRepositoryFilterSortMetadataAndSafeDeletionGuard` |
| **Componentes no exportados y permisos mínimos** | `OnboardingActivity` y `StreamActivity` tienen `exported="false"`; el APK mantiene exactamente los mismos 5 permisos mínimos de red/wakelock (`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `WAKE_LOCK`). | `testManifestSecurityAndAdaptiveIconResources`, `aapt2 dump badging` |
| **Diagnósticos y portapapeles sanitizados** | `CamLibreComponents.showDiagnosticPanel()` copia/comparte únicamente salidas de `SessionDiagnostics.buildSanitizedReport()` libres de contraseñas y tokens. | `testUrlSanitizerAndDiagnosticRedaction` |
