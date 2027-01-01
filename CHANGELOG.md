# Changelog

All notable changes to CamLibre are documented in this file.

## [1.1.0] - 2027-01-01 (Release Candidate — Mission 01)

### Universal Camera Engine 2.0
- Introduced modular engine (`com.camlibre.app.engine`): `CameraEngine`, `CameraProtocol`, `ProtocolAdapter`, `CameraCapabilities`, `CameraSession`, `CameraConnectionManager`, `CameraProfileRegistry`, `ConnectionState` (12 states), `ConnectionStateMachine`, `StreamDescriptor`, `ProbeResult`, `MediaPipeline`, and structured `CameraError`.
- Completely decoupled `MainActivity` and `StreamActivity` from protocol implementations; UI controls now bind strictly to verified `CameraCapabilities` (including ONVIF Zoom and PTZ Presets).
- Prepared multi-session `CameraConnectionManager` map keyed by `cameraId` (preventing duplicate sessions and enabling Mission 03 multi-camera views) with strict **no-protocol-fallback on `AUTH_FAILED` or `CERTIFICATE_ERROR`**.
- Extended `CameraProfile` JSON schema compatibly (`onvifEndpoint`, `secondaryStreamUrl`, `snapshotUrl`, `profileToken`, `manufacturer`, `model`, `firmwareVersion`, `lastSuccessfulProtocol`, `verifiedCapabilities`) while preserving lossless `v1.0.0`/`v1.0.1` migration.

### Protocols
- **ONVIF Engine 1.0 (`VERIFIED_SIMULATION`):** Added `OnvifClient`, `OnvifAdapter`, `OnvifAuth`, and `OnvifXmlSecurity` implementing WS-Discovery (XXE-safe), `GetSystemDateAndTime`, `GetDeviceInformation`, `GetServices`, `GetCapabilities`, `GetProfiles`, `GetStreamUri`, `GetSnapshotUri`, PTZ (`GetStatus`, `ContinuousMove`, `RelativeMove`, `AbsoluteMove`, `Stop` guaranteed on session close, `GetPresets`, `GotoPreset`), WS-Security `UsernameToken`, HTTP Basic/Digest, strict host validation on `XAddr`/`StreamUri`, and system TLS verification.
- **RTSP Engine 2.0 (`VERIFIED_SIMULATION`):** Added `RtspAdapter`, **RTSPS over TLS** with strict HTTPS hostname verification, **IPv6 (`[::1]`)** support, **G.711 A-law (`PCMA`) / μ-law (`PCMU`)** audio decoding (`G711AudioPlayer`), main/secondary stream support, and bounded `probeRtsp()`.
- **V380 Engine 2.0 (`VERIFIED_SIMULATION`):** Integrated `V380Adapter` with bounded Stage-1 capability probe (`hasPtz`), structured error classification (`1012` → `AUTH_FAILED`, `0x9c` → `FIRMWARE_UNSUPPORTED` without bypassing proprietary encryption).
- **HTTP/MJPEG Engine 2.0 (`VERIFIED_SIMULATION`):** Integrated `MjpegAdapter` with HTTPS strict cert verification, HTTP Digest fallback, configurable FPS pacing, and bounded `probe()`.

### Discovery, Onboarding & Compatibility
- Added `CameraCompatibilityRegistry` documenting **21 camera families** with honest statuses (`VERIFIED_SIMULATION`, `DOCUMENTED_COMPATIBILITY`, `EXPERIMENTAL`, `UNSUPPORTED`, `UNKNOWN`; zero fabricated `VERIFIED_HARDWARE` claims).
- Upgraded LAN discovery with `CameraDiscoveryManager` and 5-tier `DiscoveryConfidence` (`DETECTED_DEVICE` → `STREAM_VERIFIED`) plus multi-interface private LAN detection.
- Added `SmartOnboardingController` supporting 6 onboarding flows (Wi-Fi Scan, Auto by IP, ONVIF, RTSP/RTSPS, V380, HTTP/MJPEG), pre-save **Test Connection**, profile enrichment, and user-friendly errors.

### Device Lab, QA, Performance & Docs
- Created local zero-cost **Device Lab & Simulators** (`tests/lab/DeviceLabSimulators.java`) covering ONVIF, RTSP H.264/H.265/G.711/IPv6, MJPEG, V380, failure modes, and ephemeral self-signed TLS servers.
- Expanded automated QA from 22 to **38 suites** (22 Mission 00 regression + 16 Mission 01 engine/lab suites, all passing with 0 thread leaks and 0 `-Xlint:all` warnings).
- Added full Mission 01 documentation suite including `HARDWARE-VALIDATION.md` for `KEUB GXF-59` and other physical cameras.

## [1.0.1] - 2027-01-01 (Release Candidate — Mission 00)

### Security
- Replaced plaintext `SharedPreferences` password storage with authenticated **Android Keystore AES-256-GCM** encryption (`SecureCredentialCipher`) and automatic lossless `v1 → v2` migration (`CameraStore`).
- Disabled cloud/ADB backup of credentials (`android:allowBackup="false"`, `backup_rules.xml`, `data_extraction_rules.xml`).
- Added `UrlSanitizer` to strip embedded `user:pass@` from saved URLs, mask subtitles, and redact secrets/auth headers in errors and diagnostics.
- Removed all hardcoded signing passwords from `build.sh`; separated `--mode debug` and `--mode release` with mandatory env vars, no auto-regeneration of production keys, and `.sha256` output.
- Blocked cross-host HTTP redirects and HTTPS→HTTP downgrades in `MjpegClient` to protect Basic credentials.
- Stopped infinite retry loops on authentication rejections (`RTSP 401/403`, `V380 1011/1012/1018`).
- Restricted `NetworkScanner` strictly to active RFC 1918 private LAN interfaces with real subnet mask calculation.

### Stability & Multimedia
- Hardened `HardwareVideoDecoder`: strict SPS+PPS / VPS+SPS+PPS gating before `MediaCodec` init, automatic codec/SPS reconfiguration, real resolution detection via `INFO_OUTPUT_FORMAT_CHANGED`, individual NAL feeding (no silent truncation), controlled backpressure, and true rendered-frame tracking.
- Hardened MP4 recording and photo capture: automatic recording finalization/export on `onStop`/disconnect, `Mp4IntegrityChecker` ISO-BMFF (`ftyp`/`moov`/`mdat`) validation, `StatFs` free-space checks, `MediaStore` `IS_PENDING` atomic writes, retention of temp files on failure, and explicit *"solo video (sin audio)"* notices.
- Added RFC 2617 Digest `qop=auth` support and RTP sequence-number gap detection in `RtspClient` (`RtpDepacketizer`), plus strict memory caps across RTSP, V380, and MJPEG buffers.
- Added full Android lifecycle management (`onStart`/`onStop`/`onDestroy`), `ConnectivityManager.NetworkCallback` Wi-Fi monitoring, generation-guarded UI callbacks, and coalesced MJPEG rendering.

### Diagnostics, QA & CI
- Added lightweight local `SessionDiagnostics` collector and sanitized Diagnostics dialog in `StreamActivity`.
- Expanded QA suite from 6 to **22 automated unit & loopback mock-server integration tests** (`scripts/run-qa.sh`).
- Added GitHub Actions CI workflow (`.github/workflows/ci.yml`).
- Added full audit, security, test, architecture, compatibility, and build/signing documentation.

## [1.0.0] - 2027-01-01
- Initial native Android prototype supporting V380 LAN (port 8800), RTSP over TCP, HTTP/MJPEG, UDP/ONVIF discovery, PTZ/light controls, and `ceshi.ini` export.
