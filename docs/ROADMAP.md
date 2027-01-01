# CamLibre — Technical Roadmap

## Completed — Mission 00 (`v1.0.1` RC — PR #1 Draft)
- Android Keystore AES-256-GCM credential encryption, lossless migration, hardened `build.sh`, `HardwareVideoDecoder`, `Mp4IntegrityChecker`, protocol clients, local diagnostics, 22 QA suites & GitHub Actions CI.

## Completed (Simulation-Verified) — Mission 01 (`v1.1.0` RC — PR #2 Draft)
- Universal Camera Engine 2.0, ONVIF 1.0, RTSP/RTSPS 2.0 (H.265, IPv6, G.711), V380 2.0, HTTP/MJPEG 2.0, 21-Family Compatibility Registry, Smart Discovery & Onboarding, Device Lab & 38 QA suites.

## Completed (JVM/Static-Verified; Physical Pending) — Mission 02 (`v1.2.0` RC — PR #3 Draft)
- Brand Identity & CamLibre Design System 1.0 (Dark/Light WCAG 2.2 AA, Adaptive/Monochrome Icon, Splash Screen, Edge-to-Edge Android 15, EN + ES-AR), My Cameras, Recordings, Settings + App Lock/`FLAG_SECURE`, Onboarding 2.0, Live Player + PTZ Control Center & 50 QA suites.

## Completed (JVM/Lab-Verified; Android Physical Pending) — Mission 03 (`v1.3.0` RC — PR #4 Draft)
- Multi-Camera Command Center (4 tabs, 1/2/4/6/9/16 grids, non-destructive groups, Focus Mode Prev/Next), Smart Resource Manager 1.0, `DecoderPool`, `SurfaceRegistry`, `StreamScheduler`, `AdaptiveQualityController`, `MultiCameraAudioManager`, ADB runtime script & 66 QA suites.

## Completed (JVM/Lab/Fault-Injection Verified; Android Physical Pending) — Mission 04 (`v1.4.0` RC — PR #5 Draft)
- **CamLibre Local NVR Engine 1.0:** Direct H.264/H.265 MP4 remux without video re-encoding or decoder consumption (`SegmentWriter`), atomic 11-step finalization (`SegmentFinalizer`), crash-resilient recovery (`RecordingRecoveryManager`), 12-table SQLite WAL index (`RecordingDatabase` + `RecordingIndexRepository`), recurring & overnight scheduler (`RecordingScheduler`), Android 8–15 compliant `ForegroundRecordingService` (`dataSync`, `START_NOT_STICKY`).
- **Smart Storage, Forecast, Retention & Export:** `StorageBudgetManager` (clamped to real disk, path traversal & URI guards, zero `MANAGE_EXTERNAL_STORAGE`), `StorageForecastEngine` (conservative real-bitrate autonomy), `RetentionPolicyManager` (explicit opt-in, absolute protection of protected/active/external files), `ProtectedRecordingManager` (reinforced delete + local bookmarks), `RecordingExportManager` (lossless full/keyframe-aligned interval export) & zero-dependency read-only `CamLibreFileProvider`.
- **Recording Center UX (6 sub-tabs), `PlaybackActivity` & Smart Resource Manager 2.0:** Summary, Timeline (day/hour/minute + gaps + 4-cam alignment), Files, Schedules, Protected, Storage, historical player (`0.5x–4x`, cross-segment transitions, multi-cam sequential fallback), 8-tier priorities (`SAFE_FINALIZATION` #1), **Mission 05 AI Contracts** (`Mission05Contracts`, zero models, zero biometrics), Hardware Validation Kit 3.0 & **86/86 passing QA suites** (`347,376 bytes`, `0` external dependencies, USD 0).

## Planned — Mission 05 (Local On-Device Smart Events, Motion Analysis & Physical Certification)
- Execute `scripts/android-runtime-validate.sh` and `docs/HARDWARE-VALIDATION.md` Kit 3.0 on physical Android 8–15 phones + `KEUB GXF-59` / ONVIF / RTSP cameras, capturing real screenshots and 15m–24h endurance telemetry.
- Implement real 100% local on-device motion & object event detectors adhering strictly to `Mission05Contracts` (zero cloud, zero facial recognition, zero biometric identification), ONVIF PullPoint events, pre/post-event ring-buffer recording, and event-filtered timeline.
- Optional native G.711 → AAC audio transcode pipeline validated on real Android `MediaCodec` + optional TOFU TLS certificate fingerprint pinning UI.
