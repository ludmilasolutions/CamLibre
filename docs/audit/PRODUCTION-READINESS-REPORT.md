# CamLibre — Production Readiness Report (`v2.0.0 RC`)

## Veredicto honesto de lanzamiento

- **Estado del artefacto:** **`RELEASE_CANDIDATE_VERIFIED_JVM_AND_CI`** (NO se declara `PRODUCTION_READY` ni `v2.0.0 Stable` todavía).
- **Estado de ejecución Android:** **`ANDROID_RUNTIME_BLOCKED`** (el entorno de desarrollo/CI Linux x86_64 no dispone de `/dev/kvm`, `emulator`, AVDs ni teléfonos físicos por ADB).
- **Estado de validación con hardware físico:** **`HARDWARE_REQUIRED`**.

---

## 1. Criterios cumplidos para `v2.0.0 RC`

| Criterio | Estado | Evidencia |
|---|---|---|
| Compilación Android SDK 35 (API 26–35) sin errores ni advertencias `-Xlint:all` | `STATIC_VERIFIED` | `./build.sh --mode debug` y `--mode release` |
| 116 / 116 suites automatizadas (unitarias, regresión, simuladores, integración, seguridad) | `INTEGRATION_VERIFIED` | `./scripts/run-qa.sh` + GitHub Actions CI |
| Cero hallazgos P0 / P1 abiertos | `UNIT_TEST_VERIFIED` | `docs/audit/MASTER-MISSION-FINAL-AUDIT.md` |
| Cifrado AES-256-GCM de credenciales + respaldo cifrado PBKDF2+AES-256-GCM | `UNIT_TEST_VERIFIED` | `ProtocolUnitTests`, `Mission06RemoteAccessTests` |
| Firma APK v2+v3 preservando certificado original | `STATIC_VERIFIED` | `apksigner verify --verbose --print-certs` |
| Costo adicional USD 0 y 0 dependencias externas | `STATIC_VERIFIED` | `LICENSES-AND-DEPENDENCIES.md`, `Mission07ReleaseCertTests` |
| Documentación completa (Usuario, Problemas, Privacidad, Licencias, Seguridad, Rendimiento) | `STATIC_VERIFIED` | `Mission07ReleaseCertTests` M07.3 |

---

## 2. Gate obligatorio pendiente antes de promover `v2.0.0 RC` → `v2.0.0 Stable`

1. Ejecutar `./scripts/android-runtime-validate.sh build/apk/CamLibre-v2.0.0-release.apk` contra un teléfono Android físico autorizado (actualización in-place sobre `v1.0.0` / `v1.4.0`).
2. Verificar migración real de perfiles y `AndroidKeyStore` en el dispositivo.
3. Validar reproducción en vivo, PTZ, capturas y grabación MP4 real (`MediaCodec` + `MediaMuxer` + `MediaExtractor` + `MediaStore`) contra una cámara física propia (ej. **KEUB GXF-59** y/o cámara ONVIF/RTSP local).
4. Ejecutar prueba de estabilidad prolongada en dispositivo físico (rotación de segmentos, segundo plano con `ForegroundRecordingService`, rotación de pantalla, consumo de RAM y temperatura).
5. Integrar los PRs apilados (#1 a #9) a `main` únicamente tras aprobación humana explícita.
