# Changelog

All notable changes to CamLibre are documented in this file.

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
