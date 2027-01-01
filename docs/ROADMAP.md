# CamLibre — Technical Roadmap

## Completed — Mission 00 (`v1.0.1` RC)
- Android Keystore AES-256-GCM credential encryption & lossless `v1 -> v2` migration.
- Hardened `build.sh` (debug/release separation, `.sha256`), `HardwareVideoDecoder`, `Mp4IntegrityChecker`, `RtspClient`, `V380Client`, `MjpegClient`, `NetworkScanner`, local `SessionDiagnostics`, 22 QA suites, and GitHub Actions CI.

## Completed (Simulation-Verified) — Mission 01 (`v1.1.0` RC)
- **Universal Camera Engine 2.0:** Modular architecture decoupling UI from protocols (`CameraEngine`, `ProtocolAdapter`, `CameraSession`, `CameraConnectionManager`, `ConnectionStateMachine`, `CameraCapabilities`, `MediaPipeline`).
- **ONVIF Engine 1.0, RTSP/RTSPS 2.0 (IPv6 + H.265 + G.711), V380 2.0, HTTP/MJPEG 2.0.**
- **21-Family Camera Compatibility Registry**, Smart Discovery, Smart Onboarding, Device Lab & 38 QA suites.

## Completed (JVM/Static-Verified; Physical Pending) — Mission 02 (`v1.2.0` RC)
- **Original Brand Identity:** Optical Aperture Shield isotype, Adaptive + Monochrome Icon (Android 13+), native Splash Screen (Android 8–15), 19 custom vector icons.
- **CamLibre Design System 1.0:** Dark/Light/System themes mathematically verified for WCAG 2.2 AA contrast, Edge-to-Edge Android 15 `WindowInsets`, reduced motion, and reusable component library.
- **3-Tab Native Navigation:** *My Cameras* (search, favorites, locations, card/compact toggle, tablet 2-column grid, bounded `PreviewCacheManager`), *Recordings* (CamLibre-scoped local media manager with safe deletion guard), and *Settings Center* (6 sections + native `BiometricPrompt`/`KeyguardManager` App Lock + `FLAG_SECURE`).
- **Smart Onboarding 2.0 (6 Steps)**, **Professional Live Player** (digital pinch-to-zoom/pan/double-tap, Play/Pause, live `● REC` timer), **PTZ Control Center** (`PtzControlView` with guaranteed STOP + 12s timeout), full **EN + ES-AR i18n**, and **50/50 passing QA suites** (`240 KB` APK).

## Planned — Mission 03 (Multi-Camera Monitoring Center & Physical Certification)
- Execute `docs/HARDWARE-VALIDATION.md` & `docs/design/VISUAL-QA.md` on real Android 8–15 devices and physical cameras (`KEUB GXF-59`, ONVIF, RTSP, ESP32-CAM) + capture real screenshots in `docs/screenshots/`.
- Multi-camera 2×2 / 3×3 live grid powered by `CameraConnectionManager`'s multi-session map and ONVIF/RTSP sub-streams.
- Optional TOFU (Trust-On-First-Use) explicit TLS certificate pinning UI showing SHA-256 fingerprint before user consent.
- Instrumented Android tests (`androidTest`) executed on a KVM-enabled Android emulator in CI.

## Planned — Mission 04 (Smart Local Recording & Events)
- Audio muxing (G.711/AAC) inside local MP4 recordings.
- Local ONVIF Events PullPoint & on-device motion event timeline (100% local, USD 0).
