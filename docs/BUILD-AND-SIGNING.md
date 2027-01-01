# CamLibre — Build & Signing Guide

## Requirements
- **JDK:** OpenJDK 17 or 21 (`javac --release 11`)
- **Android SDK:** `platforms/android-35` and `build-tools/35.0.0` (`aapt2`, `d8`, `zipalign`, `apksigner`)
- **Zero Gradle / Internet downloads required** during compilation.

## 1. Development (Debug) Build
Debug builds use an ephemeral local `build/debug.keystore` and NEVER touch production keys:

```bash
chmod +x build.sh
./build.sh --mode debug
```

Outputs:
- `build/apk/CamLibre-v1.0.1-debug.apk`
- `build/apk/CamLibre-v1.0.1-debug.apk.sha256`

## 2. Production (Release) Build
Release builds require an **existing** signing keystore supplied via environment variables. `build.sh` intentionally refuses to run if variables are missing or if the keystore file does not exist (preventing accidental key regeneration that would break in-place upgrades).

```bash
export CAMLIBRE_KEYSTORE=/path/to/secure/camlibre-release.jks
export CAMLIBRE_KEY_ALIAS=camlibre
export CAMLIBRE_STORE_PASS="..."
export CAMLIBRE_KEY_PASS="..."

./build.sh --mode release
```

Outputs:
- `build/apk/CamLibre-v1.0.1-release.apk`
- `build/apk/CamLibre-v1.0.1-release.apk.sha256`

## 3. Verifying Signature & Upgrade Identity
To verify an upgrade APK preserves the exact same signing identity as `v1.0.0`:

```bash
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose --print-certs build/apk/CamLibre-v1.0.1-release.apk
sha256sum -c build/apk/CamLibre-v1.0.1-release.apk.sha256
```

Expected v1.0.0/v1.0.1 production certificate SHA-256 fingerprint:
`62c0a8caf6e5c7e6c0e4046d7943a31b1ba5d7522bd679bd2638474f19e6afdc`

## 4. Keystore Security Rules
- **NEVER** commit `.jks`, `.keystore`, `.p12`, or `.pem` files into Git.
- Store production keystores strictly outside the workspace with `chmod 600` permissions and offline encrypted backups.
- Rotate or revoke compromised keys immediately according to `SECURITY.md`.
