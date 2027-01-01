# CamLibre — Mission 02 Test Report (Fase R)

**Versión evaluada:** `v1.2.0` (`versionCode=4`)  
**Entorno:** Ubuntu 24.04 Linux, OpenJDK `21.0.13`, Android SDK `35` (`build-tools/35.0.0`)  
**Comando reproducible:** `./scripts/run-qa.sh`

---

## 1. Resultados reales de ejecución

| Bloque QA | Resultado | Detalle |
|---|---|---|
| **QA 1/5 — Secretos y claves privadas** | `PASS` | 0 keystores/secretos en Git. |
| **QA 2/5 — Compilación debug + `-Xlint:all` + `apksigner`** | `PASS` | 0 errores, 0 warnings, `240,804 bytes`, firma v2+v3 verificada. |
| **QA 3/5 — Guarda release sin credenciales** | `PASS` | Rechaza correctamente compilación release sin variables de entorno. |
| **QA 4/5 — Mission 00 Regression (`ProtocolUnitTests`)** | **`22 / 22 PASS`** | 0 regresiones en cifrado AES-GCM, migración, RTSP, V380, MJPEG, MP4. |
| **QA 4/5 — Mission 01 Engine & Device Lab (`Mission01EngineTests`)** | **`16 / 16 PASS`** | 0 regresiones en ONVIF, RTSPS/TLS, H.265, G.711, IPv6, Discovery, Onboarding, PTZ Stop. |
| **QA 4/5 — Mission 02 UI/UX, Accessibility, i18n & Storage (`Mission02UiUxTests`)** | **`12 / 12 PASS`** | Contraste WCAG 2.2 AA, paridad EN/ES-AR, preferencias, organizador, migración v1.2.0, caché previews, guardia de borrado seguro, capacidades, errores, manifest y perf. |
| **QA 5/5 — Metadatos `aapt2 dump badging`** | `PASS` | `versionCode='4'`, `versionName='1.2.0'`, `locales: '--_--' 'es'`, `@mipmap/ic_launcher`, 5 permisos mínimos. |
| **Release Build (`v1.2.0-release.apk`)** | `PASS` | `240,804 bytes`, certificado SHA-256 idéntico a `v1.0.0`/`v1.0.1`/`v1.1.0`. |
| **Pruebas instrumentadas en emulador Android** | `NO EJECUTADO` | Sin `/dev/kvm` ni emulador Android en esta VM. |
| **Validación en hardware físico** | `PENDIENTE` | Ver `docs/HARDWARE-VALIDATION.md` y `docs/design/VISUAL-QA.md`. |

**Total automatizado aprobado:** **`50 / 50 suites (100%)`**.

---

## 2. Cobertura de las 12 nuevas suites de Mission 02

1. `testDesignSystemWcag22ContrastDarkAndLight` — Verifica matemáticamente contraste WCAG 2.2 AA (`>= 4.5:1`, texto `>= 7.0:1`) en `DARK_PALETTE` y `LIGHT_PALETTE`.
2. `testLocalizationParityEnAndEs` — Valida parseo XML seguro, 100% paridad de claves `<string>` y `<plurals>` entre inglés y español argentino y cero cadenas vacías.
3. `testAppPreferencesPersistenceAndDefaults` — Verifica valores seguros por defecto y persistencia de las 11 preferencias.
4. `testCameraOrganizerSearchFavoritesLocationsPrivacy` — Valida búsqueda, favoritas primero, filtros/agrupación por ubicación y garantiza que la búsqueda **jamás** consulta el campo `password`.
5. `testCameraProfileV120MigrationAndLosslessBackwardCompat` — Verifica migración sin pérdidas desde perfiles `v1.0.0` hacia `v1.2.0` preservando contraseñas cifradas AES-256-GCM y nuevos metadatos UX.
6. `testPreviewCacheBoundsQuotaAndPrivacyCleanup` — Verifica sanitización anti-traversal de IDs, límite `<= 256 KB` por miniatura, borrado individual y limpieza total por privacidad.
7. `testRecordingsRepositoryFilterSortMetadataAndSafeDeletionGuard` — Verifica generación segura de nombres, extracción de cámara de origen, filtros/orden y **guardia estricta `isOwnedByCamLibre()`** bloqueando archivos fuera del alcance de CamLibre.
8. `testCapabilitiesGateControlsAccurately` — Verifica que MJPEG/ONVIF declaran capacidades reales y nunca afirman `twoWayAudio=true`.
9. `testErrorTaxonomyGuidanceAndNoAuthAutoRetry` — Verifica que `AUTH_FAILED`, `CERTIFICATE_ERROR` y `FIRMWARE_UNSUPPORTED` son no auto-reintentables y sanitizan contraseñas.
10. `testPtzSafetyTimeoutAndNoDuplicateSession` — Verifica timeout acotado de seguridad PTZ (`<= 15 s`) y ausencia de sesiones activas residuales.
11. `testManifestSecurityAndAdaptiveIconResources` — Verifica `allowBackup="false"`, `OnboardingActivity` no exportada y `<adaptive-icon>` con `<monochrome>`.
12. `testMission02PerformanceAndMemoryBaseline` — Mide latencia de ordenamiento/filtrado, ciclos de caché de miniaturas, memoria heap y delta de hilos (`0`).
