# Changelog

All notable changes to CamLibre are documented in this file.

## [1.2.0] - 2027-01-01 (Release Candidate — Mission 02)

### Brand Identity & CamLibre Design System 1.0
- Created original geometric **Optical Aperture Shield** vector isotype, Android 8–15 **Adaptive Launcher Icon** with Android 13+ **Monochrome layer** (`mipmap-anydpi-v26/ic_launcher.xml`), native **Splash Screen** (`bg_splash_screen.xml` + `values-v31/styles.xml`), and 19 custom vector icons.
- Built centralized **CamLibre Design System 1.0** (`ThemeManager`, `CamLibreComponents`, `PtzControlView`, `AppLockManager`) supporting **Dark, Light, and System themes** with mathematically verified **WCAG 2.2 AA** contrast ratios (`16.43:1` dark / `17.85:1` light primary text), `>=48dp` minimum touch targets, non-color-only state indicators, reduced-motion support, and Android 15 **Edge-to-Edge `WindowInsets`**.
- Externalized UI copy into complete **English (`values/strings.xml`)** and natural **Argentine Spanish (`values-es/strings.xml`)** with `<plurals>` and 100% verified key parity.

### Redesigned Experience & Navigation
- Implemented native **3-tab navigation** (`MainActivity`): **My Cameras**, **Recordings**, and **Settings** with state preservation across rotations and Back navigation.
- Redesigned **My Cameras** with 16:9 card view (`PreviewCacheManager` labeled *"Last available preview"*, never fake `LIVE`) and compact list toggle, 2-column tablet grid (`>=600dp`), privacy-safe search (`CameraOrganizer`, never searches passwords), favorites, dynamic location filters (`Home`, `Shop`, `Office`, `Warehouse`, `Outdoor`), sorting, and contextual BottomSheet actions.
- Built dedicated 6-step **Smart Camera Onboarding 2.0** (`OnboardingActivity`) prioritizing authorized Wi-Fi discovery, real connection test stages (zero fake percentages), show/hide password toggle, 3-part error guidance, personalization, and instant launch.
- Redesigned **Professional Live Player** (`StreamActivity`) with aspect-ratio fitting, **Digital Pinch-to-Zoom (`1.0x–4.0x`), Double-Tap Zoom, and Pan** clearly separated from optical PTZ zoom, Play/Pause, live `● REC mm:ss` indicator, real `LIVE` gating, and dedicated **`PtzControlView`** guaranteeing `PTZ:Stop` on release/cancel/detach/exit + 12s safety timeout.
- Added **Recordings & Photos Manager** (`RecordingsSectionController` + `RecordingsRepository`) scoped strictly to CamLibre MediaStore/local files with async real thumbnails, filters, share, details, and safe deletion guard (`isOwnedByCamLibre`).
- Added **Settings Center** (`SettingsSectionController` + `AppPreferences`) covering Appearance, Playback, Storage (real usage + safe cache clearing), Privacy & Security (**native `BiometricPrompt`/`KeyguardManager` App Lock + `FLAG_SECURE` recents privacy**), Diagnostics/Tools, and About CamLibre.

### QA, Build & Documentation
- Expanded automated QA from 38 to **50 suites** (`22` Mission 00 + `16` Mission 01 + `12` Mission 02) with zero `-Xlint:all` warnings, zero thread leaks, and **~235 KB** APK (`240,804 bytes`, `< 0.24 MiB`).
- Preserved original production signing certificate (`62c0a8caf6e5c7e6c0e4046d7943a31b1ba5d7522bd679bd2638474f19e6afdc`) and lossless encrypted profile migration from `v1.0.0`/`v1.0.1`/`v1.1.0`.
- Upgraded GitHub Actions CI to `actions/setup-java@v5` and `v1.2.0` artifacts.
- Added complete Design System, Brand Identity, UI Architecture, Screen Inventory, User Flows, Accessibility, Visual QA, and Mission 02 Audit/Test/Security/Performance documentation.

## [1.1.0] - 2027-01-01 (Release Candidate — Mission 01)
- Introduced Universal Camera Engine 2.0, ONVIF Engine 1.0, RTSP/RTSPS 2.0 (IPv6, H.265, G.711), V380 2.0, HTTP/MJPEG 2.0, 21-family Camera Compatibility Registry, Smart Discovery, Smart Onboarding, Device Lab & 38 QA suites.

## [1.0.1] - 2027-01-01 (Release Candidate — Mission 00)
- Replaced plaintext credentials with Android Keystore AES-256-GCM encryption & migration, hardened `build.sh`, `HardwareVideoDecoder`, `Mp4IntegrityChecker`, protocol clients, lifecycle, local `SessionDiagnostics`, 22 QA suites, and GitHub Actions CI.

## [1.0.0] - 2027-01-01
- Initial native Android prototype supporting V380 LAN (port 8800), RTSP over TCP, HTTP/MJPEG, UDP/ONVIF discovery, PTZ/light controls, and `ceshi.ini` export.
