# CamLibre — Architecture Guide (v1.0.1)

## Overview
CamLibre is a pure native Android Java application (API 26–35, zero third-party runtime dependencies) designed for local LAN Wi-Fi IP camera viewing without ads, telemetry, or cloud lock-in.

## Module Architecture

```mermaid
flowchart TD
    UI["UI Layer\nMainActivity / StreamActivity"] --> Store["Storage & Security\nCameraStore + SecureCredentialCipher + UrlSanitizer"]
    UI --> Disc["Discovery\nNetworkScanner (V380 UDP / ONVIF / LAN Probe)"]
    UI --> Diag["Diagnostics\nSessionDiagnostics (Local Sanitized Ring Buffer)"]
    UI --> Proto["Protocol Engines\nV380Client / RtspClient / MjpegClient"]
    Proto --> Media["Media Pipeline\nHardwareVideoDecoder (MediaCodec + MediaMuxer)\nAdpcmAudioPlayer (AudioTrack)\nMp4IntegrityChecker"]
```

## Package Breakdown
- **`com.camlibre.app.security`**
  - `SecureCredentialCipher`: AES-256-GCM authenticated encryption backed by `AndroidKeyStore` (`v2:` format).
  - `UrlSanitizer`: Extracts/strips embedded URL credentials, masks URLs, scrubs secrets/auth headers, and checks RFC 1918 LAN membership.
- **`com.camlibre.app.storage`**
  - `CameraStore`: Atomic persistence in `SharedPreferences`, automatic lossless v1→v2 credential migration, non-destructive Keystore error handling, and `IS_PENDING` `ceshi.ini` export.
- **`com.camlibre.app.protocol`**
  - `V380Auth` / `V380Client`: LAN TCP port 8800 client with classic (`v2`) and modern (`v31`) auth negotiation, bounded frame reassembly, PTZ, and light controls.
  - `RtspClient`: RTSP over TCP (interleaved) client supporting Basic + Digest (`qop=auth`), SDP parsing, and sequence-checked RFC 6184/7798 RTP depacketization.
  - `MjpegClient`: Bounded HTTP MJPEG/snapshot client with dimension validation, safe same-host redirect policy, and immediate cancellation.
- **`com.camlibre.app.discovery`**
  - `NetworkScanner`: RFC 1918-restricted 3-in-1 LAN scanner (V380 UDP 10008/10009, ONVIF WS-Discovery 3702, real-prefix subnet probe).
- **`com.camlibre.app.media`**
  - `HardwareVideoDecoder`: Hardware `MediaCodec` H.264/H.265 decoder with strict parameter-set gating, `INFO_OUTPUT_FORMAT_CHANGED` resolution tracking, backpressure recovery, and video-only `MediaMuxer` MP4 recording.
  - `Mp4IntegrityChecker`: ISO-BMFF atom validator (`ftyp`, `moov`, `mdat`) and `StatFs` free-space guard.
  - `AdpcmAudioPlayer`: Bounded 8 kHz IMA-ADPCM decoder and `AudioTrack` player.
- **`com.camlibre.app.diagnostics`**
  - `SessionDiagnostics`: Thread-safe local telemetry ring buffer and sanitized diagnostic report generator.
- **`com.camlibre.app.ui`**
  - `MainActivity`: Saved camera list, LAN scanner UI, camera editor with legacy protocol warnings, and `ceshi.ini` helper.
  - `StreamActivity`: Lifecycle-managed fullscreen viewer (`onStart`/`onStop` pause/resume, Wi-Fi `NetworkCallback`, generation-guarded callbacks, `IS_PENDING` MediaStore exports, Diagnostics dialog).

## Threading & Lifecycle Guarantees
- Network protocol workers run on dedicated daemon/interruptible threads (`V380Client-Worker`, `RtspClient-Worker`, `MjpegClient-Worker`) with explicit socket/connection closure on `stop()`.
- `StreamActivity` increments `streamGeneration` on every stream start/stop, preventing stale background callbacks from mutating UI state.
- Passing to background (`onStop`) or losing the video surface finalizes and exports any active MP4 recording before releasing `MediaCodec` and closing sockets.
