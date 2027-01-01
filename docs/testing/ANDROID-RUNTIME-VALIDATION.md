# CamLibre — Android Runtime Validation Gate (Fase B — Mission 04 v1.4.0)

## 1. Resultado oficial re-verificado en Mission 04

**Estado:** `ANDROID_RUNTIME_BLOCKED` (re-inspeccionado el 2027-01-01 en el servidor cloud actual y en GitHub Actions Ubuntu sin `/dev/kvm`).

## 2. Relevamiento real del entorno

| Componente | Estado verificado |
|---|---|
| Sistema operativo | Ubuntu 24.04 — Linux `6.18.65` x86_64 |
| CPU / RAM / Disco | 4 vCPU Intel Xeon 8581C / 15 GiB RAM / 85 GB libres |
| Android SDK & ADB | `/opt/android-sdk` (`android-35`, `build-tools/35.0.0`, `adb 37.0.1`) |
| Dispositivos ADB conectados | `0` (`adb devices` vacío) |
| `/dev/kvm`, `emulator`, AVDs | **Ausentes** |

## 3. Script ADB ampliado para v1.4.0 ([`scripts/android-runtime-validate.sh`](../../scripts/android-runtime-validate.sh))

```bash
chmod +x scripts/android-runtime-validate.sh
./scripts/android-runtime-validate.sh build/apk/CamLibre-v1.4.0-release.apk
```

En cualquier teléfono Android físico autorizado (API 26–35) conectado por USB, el script valida automáticamente sin costo:
1. Actualización in-place (`adb install -r`) desde `v1.3.0` preservando perfiles cifrados AES-256-GCM.
2. Arranque de `MainActivity` sin `FATAL EXCEPTION` en `logcat`.
3. Inspección de la base SQLite `camlibre_nvr_index.db` y almacenamiento privado (en builds debug).
4. Ciclo de segundo plano (`KEYCODE_HOME`) y retorno.
5. Memoria PSS real (`dumpsys meminfo com.camlibre.app`) y servicios activos (`dumpsys activity services`).
6. Captura PNG real en `docs/screenshots/mission-04/01-main-runtime.png`.
