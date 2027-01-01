# CamLibre — Technical Roadmap

## Completed — Mission 00 (v1.0.1 Release Candidate)
- Android Keystore AES-256-GCM credential encryption & lossless `v1 → v2` migration.
- Hardened `build.sh` with separated debug/release signing and SHA-256 verification.
- Hardened `HardwareVideoDecoder` (strict parameter-set gating, codec/resolution reconfiguration, backpressure, no truncation) and ISO-BMFF MP4 validation (`Mp4IntegrityChecker`).
- Hardened `RtspClient`, `V380Client`, `MjpegClient`, `NetworkScanner`, and Android lifecycle (`MainActivity` / `StreamActivity`).
- Local sanitized `SessionDiagnostics` UI + 22 automated JVM/mock-server QA suites + GitHub Actions CI.

## Completed (Simulation-Verified) — Mission 01 (v1.1.0 Release Candidate)
- **Universal Camera Engine 2.0:** Modular architecture (`CameraEngine`, `ProtocolAdapter`, `CameraSession`, `CameraConnectionManager`, `ConnectionStateMachine`, `CameraCapabilities`, `MediaPipeline`, `CameraProfileRegistry`) completely decoupling UI from camera protocols.
- **ONVIF Engine 1.0:** WS-Discovery (XXE-safe), `GetSystemDateAndTime`, `GetDeviceInformation`, `GetServices`, `GetCapabilities`, `GetProfiles`, `GetStreamUri`, `GetSnapshotUri`, PTZ (`GetStatus`, `ContinuousMove`, `RelativeMove`, `AbsoluteMove`, `Stop` guaranteed on close, `GetPresets`, `GotoPreset`), WS-Security UsernameToken + HTTP Basic/Digest, strict endpoint validation and TLS certificate verification.
- **RTSP Engine 2.0:** RTSPS (TLS with strict hostname validation), IPv6 (`[::1]`), H.264/H.265, G.711 A-law/μ-law audio (`G711AudioPlayer`), main/secondary stream support, bounded `probeRtsp()`.
- **V380 Engine 2.0 & HTTP/MJPEG Engine 2.0:** Independent adapters with real capability probing, HTTP Digest auth, FPS pacing, and structured error classification.
- **Camera Compatibility Registry:** 21 IP/Wi-Fi camera families transparently classified (`VERIFIED_SIMULATION`, `DOCUMENTED_COMPATIBILITY`, `EXPERIMENTAL`, `UNSUPPORTED`, `UNKNOWN`).
- **Smart Device Discovery & Smart Camera Onboarding:** 5-level confidence model, 6 onboarding modes, pre-save *Test Connection*, friendly error taxonomy, and capability-gated UI controls.
- **Device Lab & Hardware Validation Kit:** Free local loopback simulator suite (`DeviceLabSimulators`) + **38/38 automated QA suites** + physical validation guide for `KEUB GXF-59` and other authorized cameras.

## Planned — Mission 02 (Modern UX, Visual Redesign & Physical Certification)
- Execute `docs/HARDWARE-VALIDATION.md` on physical Android 8–15 devices and real cameras (`KEUB GXF-59`, ONVIF, RTSP, ESP32-CAM) to promote verified models to `VERIFIED_HARDWARE`.
- Modern visual redesign of `MainActivity`, onboarding wizard, compatibility explorer, and live viewer (`StreamActivity`) with pinch-to-zoom/pan gestures and improved accessibility.
- Optional TOFU (Trust-On-First-Use) explicit certificate pinning UI for local LAN cameras using self-signed HTTPS/RTSPS certificates (showing full SHA-256 fingerprint before user consent).
- Biometric / device-credential lock option before viewing or editing saved camera profiles.
- Instrumented `androidTest` execution on Android emulator in CI (verifying real `AndroidKeyStore`, `MediaCodec`, `MediaMuxer`, and `MediaStore`).

## Planned — Mission 03 (Multi-Camera Grid, Local Events & Enhanced Recording)
- Multi-camera 2×2 / 3×3 live grid UI leveraging Mission 01's multi-session `CameraConnectionManager` map and secondary sub-streams.
- Optional audio muxing (AAC/PCM) inside local MP4 recordings.
- ONVIF Events PullPoint / local motion alert integration (100% local, USD 0).
