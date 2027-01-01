# Changelog

All notable changes to CamLibre are documented in this file.

## [2.0.0] - 2027-01-01 (Release Candidate — Mission 07)

### Production Certification, Documentation & Release Readiness
- Completed final security, manifest, concurrency, and zero-dependency audit across all 96 Java classes (`0` `-Xlint:all` warnings, `0` external dependencies, USD 0 additional cost).
- Added complete user & governance documentation: `docs/USER-MANUAL.md`, `docs/TROUBLESHOOTING.md`, `PRIVACY-POLICY.md`, `LICENSES-AND-DEPENDENCIES.md`, and the 5 Master Certification Reports (`docs/audit/MASTER-MISSION-FINAL-AUDIT.md`, `docs/audit/PRODUCTION-READINESS-REPORT.md`, `docs/testing/ANDROID-VALIDATION-MATRIX.md`, `docs/security/FINAL-SECURITY-REPORT.md`, `docs/performance/FINAL-PERFORMANCE-REPORT.md`).
- Expanded automated QA to **116 / 116 suites** (`Mission07ReleaseCertTests`), bumped to `versionCode=10` / `versionName=2.0.0`, preserved original signing certificate for `CamLibre-v2.0.0-release.apk`, and maintained honest `ANDROID_RUNTIME_BLOCKED` / `HARDWARE_REQUIRED` certification status pending physical device execution.

## [1.6.0] - 2027-01-01 (Release Candidate — Mission 06)

### Secure Remote Access & Encrypted Local Config Backup
- Implemented `RemoteAccessManager` (`com.camlibre.app.remote`) enforcing local-first priority (`LAN_DIRECT` → `VPN_PRIVATE` → `REMOTE_TLS_AUTHORIZED`), Android `TRANSPORT_VPN` and WireGuard/Tailscale overlay detection (`100.64.0.0/10`, `fc00::/7`), explicit opt-in disabled by default, unencrypted WAN warnings, cellular data-saver stream selection, strict TLS certificate validation, and zero UPnP/port-forwarding/cloud relays.
- Implemented `EncryptedConfigBackupManager` using standard JCA `PBKDF2WithHmacSHA256` (100,000 iterations, random 16B salt) + `AES-256-GCM` (12B IV, 128-bit tag), zero plaintext credentials, zero private recordings, tamper/wrong-password rejection, in-file deduplication, and conflict isolation.
- Expanded automated QA to **110 / 110 suites** (`Mission06RemoteAccessTests`).

## [1.5.0] - 2027-01-01 (Release Candidate — Mission 05)

### Local Intelligence Engine & Smart Motion Detection
- Implemented `com.camlibre.app.ai.*`: `DetectionZoneManager` (ROI + Ignore Zones), `MotionDetector` (on-device luma-compensated adaptive background differencing with lighting/night-noise suppression and duration gating; zero facial/biometric recognition), `EventDeduplicator` (honest `NEURAL_OBJECT_MODEL_UNAVAILABLE` status, event merging, cooldown), `SmartAlertManager` (local Android notifications + thermal/battery/recording adaptive throttling), and `EventRecordingCoordinator` (strictly memory-bounded pre-event ring buffer wired to `LocalNvrEngine`).
- Expanded automated QA to **102 / 102 suites** (`Mission05LocalAiTests`).

## [1.4.1] - 2027-01-01 (Release Candidate — Mission 04.1)

### End-to-End NVR Integration & Reliability Certification
- Wired full production pipeline (`Camera → ProtocolAdapter → CameraSession → MediaPipeline.EncodedFrameTap → CameraConnectionManager → LocalNvrEngine → SegmentWriter → SegmentFinalizer → RecordingIndexRepository → RecordingTimelineEngine → PlaybackEngine`) supporting headless recording without `Surface`.
- Fixed filename collisions (`cameraId + sessionId + segmentId + ms + seq`), off-UI async finalization with per-session `writeLock`, safe recovery excluding active temp files while recovering orphan `.publishing` files, `Mp4IntegrityChecker.validateDeepAndroidMedia`, live `evaluateSchedulesTick`, Intelligent Storage 2.0 auto-enforcement, and interactive Timeline/Schedule controls.
- Expanded automated QA to **94 / 94 suites** (`Mission041IntegrationTests`).

## [1.4.0] - 2027-01-01 (Release Candidate — Mission 04)

### CamLibre Local NVR Engine 1.0 & Direct Stream Recording
- Implemented modular local NVR engine (`com.camlibre.app.nvr.*`): `LocalNvrEngine`, `RecordingState` (11 atomic idempotent states), `RecordingPolicyEngine` (modes `DISABLED`/`MANUAL`/`CONTINUOUS`/`SCHEDULED`, conflict resolution preventing duplicate streams, battery/charging/thermal guards, continuous & audio OFF by default), `SegmentWriter` (direct H.264/H.265 MP4 remux without video re-encoding or decoder consumption, keyframe-aligned 1/5/10/15/30/60 min segmentation defaulting to 5 min, monotonic PTS guard, automatic resolution/codec-change rotation, honest AAC vs G.711/ADPCM & MJPEG classification), `SegmentFinalizer` (atomic 11-step ISO-BMFF validation & publication preserving temp files on any failure), `RecordingRecoveryManager` (copy-first recovery + explicit-authorization-only cleanup), and `RecordingScheduler` (recurring weekly windows, overnight midnight wrap-around, timezone awareness, overlap detection, Android restriction reporting).
- Implemented local 12-table SQLite WAL index (`RecordingDatabase` + `RecordingIndexRepository`) with parameterized queries (zero SQL injection), pagination, disk reconciliation, and zero stored passwords.
- Added Android 8–15 compliant `ForegroundRecordingService` (`foregroundServiceType="dataSync"`, persistent notification with active camera count + Stop action, `START_NOT_STICKY`).

### Timeline, Playback, Storage, Retention, Export & Smart Resource Manager 2.0
- Added `RecordingTimelineEngine` (day/hour/minute zoom, explicit `INTERRUPTION_GAP` tracking, timestamp seek, 4-camera alignment), `PlaybackEngine` (API-gated `0.5x–4x` speeds, cross-segment discontinuity/corrupt handling, multi-camera sequential fallback), and native `PlaybackActivity`.
- Redesigned Recording Center (`RecordingsSectionController`) into 6 Design-System sub-tabs (`Summary | Timeline | Files | Schedules | Protected | Storage`) with 100% EN + ES-AR localization parity.
- Added `StorageBudgetManager` (real-disk clamping, canonical path traversal & URI guards, zero `MANAGE_EXTERNAL_STORAGE`), `StorageForecastEngine` (conservative real-bitrate autonomy), `RetentionPolicyManager` (explicit opt-in; never deletes protected/active/exporting/external files), `ProtectedRecordingManager` (reinforced delete confirmation + local bookmarks), `RecordingExportManager` (lossless full-segment & keyframe-aligned interval export with cancellation), and zero-dependency read-only `CamLibreFileProvider`.
- Upgraded `ResourceBudgetManager` to **Smart Resource Manager 2.0** (8-tier `TaskPriority` with `SAFE_FINALIZATION` #1 + NVR disk/export/playback budgets) and added **Mission 05 AI Contracts** (`com.camlibre.app.nvr.ai.Mission05Contracts`, zero models, zero fake detectors, zero biometric identification).

### QA, Benchmarks, CI & Hardware Validation Kit 3.0
- Expanded automated QA from 66 to **86 suites** (`22 M00 + 16 M01 + 12 M02 + 16 M03 + 20 M04`) including Recording Device Lab, finalizer fault-injection across every stage, NVR benchmarks, and zero thread leaks.
- Upgraded `scripts/android-runtime-validate.sh` and `docs/HARDWARE-VALIDATION.md` to Kit 3.0 + sanitized NVR diagnostics in Settings.
- Updated GitHub Actions CI for `v1.4.0` (`347,376 bytes`, `~339 KiB`, `0` external dependencies, original signing certificate preserved).

## [1.3.0] - 2027-01-01 (Release Candidate — Mission 03)

### Multi-Camera Command Center & Engine
- Added modular **Multi-Camera Engine** (`com.camlibre.app.multicam.*`): `MultiCameraManager`, `MultiCameraTileState`, `MonitoringLayout` (`1, 2, 4, 6, 9, 16` responsive portrait/landscape grids), `MonitoringGroupRepository` (persistent non-destructive monitoring scenes with favorites, camera reordering, and automatic deleted-camera pruning), `DecoderPool` (recording-safe priority eviction + 3-failure loop guard), `SurfaceRegistry` (generational callback guard), `StreamPriorityManager` (6-tier deterministic ranking), `AdaptiveQualityController` (real sub-stream policy with 10s hysteresis and recording freeze), `StreamScheduler` (180ms staggered starts, ±20% jittered exponential backoff, zero auto-retry on auth/TLS/firmware failures), `ConnectionHealthMonitor`, and `MultiCameraAudioManager` (all muted by default, exclusive single-camera selective audio with native `AudioFocus`).
- Upgraded main navigation (`CamLibreComponents.BottomNavBar` + `MainActivity`) to **4 tabs**: **Cameras**, **Monitoring** (`MonitoringSectionController` with new `ic_cl_monitor.xml` vector icon), **Recordings**, and **Settings**, automatically pausing multi-camera streams when switching tabs or backgrounding (`onStop`).
- Added **Focus Mode** handoff from Command Center to `StreamActivity` (`EXTRA_GROUP_CAMERA_IDS` + accessible 48dp `◀`/`▶` group camera switchers that cleanly tear down the previous session before opening the next, including MJPEG ↔ H.264/RTSP switching).

### Smart Resource Manager 1.0 & Thermal Protection
- Added `com.camlibre.app.resources.*`: `DeviceCapabilityProfiler` (dynamic multi-factor classification `LIMITED`/`STANDARD`/`ADVANCED`/`HIGH_PERFORMANCE` with conservative hardware `MediaCodec` instance discount), `ResourceBudgetManager` (5 operating profiles `AUTO`/`MAX_SAVINGS`/`BALANCED`/`HIGH_PERFORMANCE`/`CUSTOM` with hard device safety clamping), and `ThermalProtectionManager` (5-level progressive throttling with 15s cooldown recovery).
- Added **Performance & Smart Resources** settings section and **Hardware Validation Kit 2.0** one-tap sanitized export in `SettingsSectionController`, with 100% EN + ES-AR localization parity.

### Android Runtime Gate, Device Lab, QA & CI
- Executed Phase B Android Runtime Validation Gate (honestly classified `ANDROID_RUNTIME_BLOCKED` on KVM-less cloud VM) and delivered zero-cost local ADB validation script (`scripts/android-runtime-validate.sh`) + `docs/HARDWARE-VALIDATION.md` Kit 2.0.
- Expanded automated QA from 50 to **66 suites** (`22 M00 + 16 M01 + 12 M02 + 16 M03`) including simultaneous multi-protocol loopback Device Lab (RTSP H.264/H.265 + V380 + MJPEG + ONVIF + 401 error isolation), 1–16 slot scaling, stress cycling (`0` thread leaks), and JVM/loopback benchmarks.
- Updated `.github/workflows/ci.yml` with branch `concurrency` cancellation and `v1.3.0` artifacts (`281,840 bytes`, `< 276 KiB`, `0` external dependencies, original signing certificate preserved).
- Added full Mission 03 architecture, UX, profiling, benchmark, testing, audit, security, and performance documentation (19 documents).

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
