# Mission 04 Visual Captures — Status

**Estado actual:** Sin capturas reales generadas en este entorno (`ANDROID_RUNTIME_BLOCKED` — la VM cloud carece de `/dev/kvm`, binario `emulator`, imágenes AVD y dispositivos Android conectados vía ADB).

Para capturar pantallas reales del **Recording Center (6 pestañas)**, **PlaybackActivity** y el **Command Center** en tu teléfono Android físico por USB:

```bash
./scripts/android-runtime-validate.sh build/apk/CamLibre-v1.4.0-release.apk docs/screenshots/mission-04
```

Nunca se incluyen mockups ni imágenes fabricadas haciéndolas pasar por capturas reales.
