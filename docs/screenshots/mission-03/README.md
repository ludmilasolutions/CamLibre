# Mission 03 Visual Captures — Status

**Estado actual:** Sin capturas reales generadas en este entorno (`ANDROID_RUNTIME_BLOCKED` — la VM cloud carece de `/dev/kvm`, binario `emulator`, imágenes AVD y dispositivos Android conectados vía ADB).

Siguiendo la regla estricta de transparencia de CamLibre:
- **No** se incluyen mockups ni renders conceptuales haciéndolos pasar por capturas reales de la aplicación.
- Para generar capturas reales directamente desde tu teléfono Android conectado por USB, ejecutá:

```bash
./scripts/android-runtime-validate.sh build/apk/CamLibre-v1.3.0-release.apk
```

El script guardará automáticamente capturas PNG reales en este directorio (`docs/screenshots/mission-03/`).
