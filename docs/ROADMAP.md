# CamLibre — Technical Roadmap

## Completed — Mission 00 (v1.0.1 Release Candidate)
- Android Keystore AES-256-GCM credential encryption & lossless v1→v2 migration.
- Hardened `build.sh` with separated debug/release signing and SHA-256 verification.
- Hardened `HardwareVideoDecoder` (strict parameter-set gating, codec/resolution reconfiguration, backpressure, no truncation) and ISO-BMFF MP4 validation (`Mp4IntegrityChecker`).
- Hardened `RtspClient`, `V380Client`, `MjpegClient`, `NetworkScanner`, and Android lifecycle (`MainActivity` / `StreamActivity`).
- Local sanitized `SessionDiagnostics` UI + 22 automated JVM/mock-server QA suites + GitHub Actions CI.

## Planned — Mission 01 (Hardware Validation & ONVIF Auto-Discovery)
- Physical hardware validation across Android 8–15 devices and real V380 Pro / RTSP / ONVIF cameras.
- Instrumented Android tests (`androidTest`) executed on an Android emulator in CI (verifying real `AndroidKeyStore`, `MediaCodec`, `MediaMuxer`, and `MediaStore`).
- ONVIF `GetProfiles` / `GetStreamUri` SOAP resolution so ONVIF cameras populate real verified RTSP URLs instead of heuristic suggestions.
- ONVIF SOAP PTZ support for standard ONVIF motorized cameras.

## Planned — Mission 02 (Enhanced Viewer & Recording)
- Optional AAC/PCM audio muxing inside MP4 recordings (currently video-only).
- Pinch-to-zoom & pan gesture support on live video.
- Multi-camera 2×2 grid view for monitoring multiple LAN cameras simultaneously.
- Biometric / device-credential lock option before viewing or editing saved camera credentials.
