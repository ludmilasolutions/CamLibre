# CamLibre — Technical Roadmap

## Completed — Mission 00 (`v1.0.1` RC — PR #1 Draft)
- Android Keystore AES-256-GCM credential encryption & lossless `v1 → v2` migration.
- Hardened `build.sh` (debug/release separation, `.sha256`), `HardwareVideoDecoder`, `Mp4IntegrityChecker`, `RtspClient`, `V380Client`, `MjpegClient`, `NetworkScanner`, local `SessionDiagnostics`, 22 QA suites, and GitHub Actions CI.

## Completed (Simulation-Verified) — Mission 01 (`v1.1.0` RC — PR #2 Draft)
- **Universal Camera Engine 2.0:** Modular architecture decoupling UI from protocols (`CameraEngine`, `ProtocolAdapter`, `CameraSession`, `CameraConnectionManager`, `ConnectionStateMachine`, `CameraCapabilities`, `MediaPipeline`).
- **ONVIF Engine 1.0, RTSP/RTSPS 2.0 (IPv6 + H.265 + G.711), V380 2.0, HTTP/MJPEG 2.0.**
- **21-Family Camera Compatibility Registry**, Smart Discovery, Smart Onboarding, Device Lab & 38 QA suites.

## Completed (JVM/Static-Verified; Physical Pending) — Mission 02 (`v1.2.0` RC — PR #3 Draft)
- **Original Brand Identity & CamLibre Design System 1.0:** Dark/Light/System WCAG 2.2 AA themes, Adaptive + Monochrome Icon, Splash Screen, Edge-to-Edge Android 15, EN + ES-AR i18n.
- **Redesigned UX:** My Cameras, Recordings Manager, Settings Center (with native `BiometricPrompt`/`KeyguardManager` App Lock + `FLAG_SECURE`), Smart Onboarding 2.0, Professional Live Player (Digital Pinch-to-Zoom/Pan), PTZ Control Center (`PtzControlView`), and 50/50 QA suites (`240,804 bytes`).

## Completed (JVM/Device-Lab-Verified; Android Physical Pending) — Mission 03 (`v1.3.0` RC — PR #4 Draft)
- **Android Runtime Validation Gate:** Honest environment audit (`ANDROID_RUNTIME_BLOCKED` on KVM-less cloud VM) + zero-cost ADB validation script (`scripts/android-runtime-validate.sh`) + **Hardware Validation Kit 2.0** with one-tap sanitized export in Settings.
- **Smart Resource Manager 1.0:** `DeviceCapabilityProfiler` (`LIMITED`/`STANDARD`/`ADVANCED`/`HIGH_PERFORMANCE` with conservative hardware decoder discount), `ResourceBudgetManager` (5 profiles `AUTO`/`MAX_SAVINGS`/`BALANCED`/`HIGH_PERFORMANCE`/`CUSTOM` with hard device clamping), and `ThermalProtectionManager` (5-level progressive throttling + 15s cooldown recovery).
- **Multi-Camera Engine & 4-Tab Command Center:** `MultiCameraManager`, `MonitoringLayout` (`1/2/4/6/9/16`), `MonitoringGroupRepository` (non-destructive groups), `DecoderPool` (recording-safe eviction + 3-failure loop guard), `SurfaceRegistry` (generational guard), `StreamPriorityManager` (6 tiers), `AdaptiveQualityController` (real sub-stream only + 10s hysteresis), `StreamScheduler` (staggered starts + ±20% jitter backoff + zero retry on auth/TLS/firmware), `ConnectionHealthMonitor`, `MultiCameraAudioManager` (all muted default, 1 selective source), and **Focus Mode** Prev/Next switching in `StreamActivity`.
- **Multi-Camera Device Lab, Benchmarks & CI:** 66/66 QA suites passing (`0` warnings, `0` thread leaks), CI concurrency cancellation, preserved original signing certificate, APK **`281,840 bytes`** (`~275 KiB`, `0` external dependencies, USD 0 cost).

## Planned — Mission 04 (Smart Local Recording, NVR Lite & Physical Certification)
- Execute `scripts/android-runtime-validate.sh` and `docs/HARDWARE-VALIDATION.md` on real Android 8–15 hardware + physical `KEUB GXF-59` / ONVIF / RTSP / ESP32-CAM cameras, capturing genuine screenshots in `docs/screenshots/`.
- Audio muxing (G.711/AAC) inside local MP4 recordings + continuous/scheduled local ring-buffer recording with strict storage quotas.
- Local ONVIF Events PullPoint & on-device motion event timeline (100% local, USD 0).
- Optional explicit TOFU (Trust-On-First-Use) TLS certificate fingerprint pinning UI.
- Optional instrumented Android tests (`androidTest`) when executed on a KVM-enabled host/device.
