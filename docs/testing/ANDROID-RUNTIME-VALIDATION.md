# CamLibre — Android Runtime Validation Gate (Fase B)

## 1. Resultado oficial del Gate

**Estado:** `ANDROID_RUNTIME_BLOCKED` (en el servidor cloud de ejecución actual y en runners GitHub Actions Ubuntu estándar sin aceleración KVM dedicada para emulador Android).

> CamLibre **no** presenta pruebas JVM ni simuladores loopback como ejecución real en Android. Este documento registra con transparencia el relevamiento técnico exacto del entorno y entrega la herramienta gratuita lista para ejecutar validación real apenas haya un teléfono Android conectado por USB/ADB.

## 2. Relevamiento real del entorno ejecutado en Fase B

| Componente | Resultado verificado |
|---|---|
| Sistema operativo | Ubuntu 24.04 — Linux `6.18.65` x86_64 |
| CPU | 4 núcleos (Intel Xeon 8581C) |
| Memoria RAM | 15 GiB total (~13+ GiB libres) |
| Disco libre | 85 GB disponibles |
| Android SDK | `/opt/android-sdk` — `platforms;android-35`, `build-tools;35.0.0` |
| ADB (`platform-tools`) | Instalado (`Android Debug Bridge version 1.0.41 / 37.0.1`) |
| Dispositivos ADB conectados | `0` dispositivos (`adb devices` vacío) |
| Aceleración KVM (`/dev/kvm`) | **No disponible** (contenedor cloud sin virtualización anidada) |
| Binario `emulator` | **No instalado** |
| Imágenes AVD (`~/.android/avd`) | **Inexistentes** |

### Evaluación de estrategias gratuitas (Fase B2)

1. **Teléfono Android físico vía ADB:** Prioridad #1 — no conectado en este contenedor remoto. Se creó [`scripts/android-runtime-validate.sh`](../../scripts/android-runtime-validate.sh) para que el propietario lo ejecute localmente en un solo comando.
2. **Emulador Android existente:** Inexistente en la VM.
3. **Emulador Android con KVM:** Bloqueado por ausencia de `/dev/kvm`.
4. **Emulación por software (ARM/x86 sin KVM):** Descartada deliberadamente tras evaluar recursos: requiere descargar ~1,5–2,5 GB de system-image + emulator y falla/timeout en pruebas `MediaCodec`/`Surface` en contenedores sin GPU ni KVM, dando falsos negativos poco confiables.
5. **Servicios pagos de granjas de dispositivos:** Rechazados por el principio obligatorio **CAMLIBRE ZERO COST FIRST (USD 0)**.

## 3. Script automatizado de validación ADB gratuita (`scripts/android-runtime-validate.sh`)

Cuando conectes un teléfono Android autorizado con Depuración USB activada:

```bash
chmod +x scripts/android-runtime-validate.sh
./scripts/android-runtime-validate.sh build/apk/CamLibre-v1.3.0-release.apk
```

El script ejecuta automáticamente sin costo:
1. Verifica que `adb devices` detecte un dispositivo físico o emulador autorizado.
2. Instala o actualiza in-place (`adb install -r`) preservando perfiles cifrados existentes.
3. Registra modelo, versión Android, API level y RAM.
4. Lanza `com.camlibre.app/.ui.MainActivity`, verifica que el proceso siga vivo sin crashes (`FATAL EXCEPTION` / `AndroidRuntime` ausentes en `logcat`).
5. Prueba cambio de orientación, segundo plano (`KEYCODE_HOME`) y retorno a primer plano.
6. Captura screenshots reales del dispositivo en `docs/screenshots/mission-03/` y vuelca métricas de memoria (`dumpsys meminfo com.camlibre.app`).

## 4. Checklist de transición a `ANDROID_RUNTIME_VERIFIED`

Para promover el estado de `ANDROID_RUNTIME_BLOCKED` a `ANDROID_RUNTIME_VERIFIED`, el propietario debe ejecutar `scripts/android-runtime-validate.sh` + la guía `docs/HARDWARE-VALIDATION.md` en al menos un dispositivo Android físico (API 26–35) y adjuntar los resultados y capturas reales.
