# CamLibre — Compatibility Matrix (v1.0.1)

This matrix strictly distinguishes what has been verified through automated tests from what still requires Android emulator or physical camera validation. **CamLibre does not claim universal compatibility based solely on compilation.**

| Capability / Target | Automated Tests (JVM / Mock Servers) | Android Emulator | Physical Hardware | Status / Notes |
| --- | :---: | :---: | :---: | --- |
| **AES-256-GCM Credential Encryption & Migration (v1→v2)** | Verified | Pending | Pending | JCA AES-GCM + migration + Keystore error preservation verified; real hardware-backed `AndroidKeyStore` pending device smoke test |
| **URL & Diagnostic Credential Redaction** | Verified | Pending | Pending | Confirmed zero password/token leakage in subtitles, errors, and diagnostic reports |
| **V380 LAN Auth & H.264 Framing (Port 8800, unencrypted LAN)** | Verified (Mock TCP) | Pending | Pending | `1167`/`1168`, `301`/`401`, `303`, `0x7f` framing & `1012` stop verified against loopback mock server; real camera hardware test required |
| **V380 Pro Newer Firmwares (Encrypted Port 8800 / `-11` `0x9c`)** | Verified (Detection) | Pending | Pending | Cleanly detects non-Annex-B/0x9c rejection and informs user; CamLibre does NOT bypass vendor encryption |
| **V380 PTZ, Light & IMA-ADPCM Audio** | Partial (Packet/ADPCM unit) | Pending | Pending | Packet framing & ADPCM decode tested; physical motor/LED/speaker behavior requires real V380 hardware |
| **RTSP over TCP (H.264 / H.265, Basic & Digest qop=auth)** | Verified (Mock TCP) | Pending | Pending | Handshake, SDP, FU-A fragmentation, packet-loss discard, and 401 stop verified; real vendor RTSP interoperability pending |
| **ONVIF WS-Discovery (`239.255.255.250:3702`)** | Verified (Parser) | Pending | Pending | XML `ProbeMatch`/`XAddrs` parser tested; multicast delivery across real Wi-Fi routers pending physical test |
| **HTTP / MJPEG & Snapshots** | Verified (Mock TCP + Bounds) | Pending | Pending | Frame size cap, downsampling math, and cross-host redirect block verified; live `BitmapFactory` rendering pending device test |
| **Hardware Decoding (`MediaCodec`) & MP4 Recording (`MediaMuxer`)** | Partial (NAL + ISO-BMFF) | Pending | Pending | Annex-B splitting & MP4 `ftyp`/`moov`/`mdat` validator verified; live `MediaCodec` + `MediaMuxer` + `PixelCopy` pending Android device |
| **Android 8.0–9 (API 26–28) Storage Export** | Compiled (`minSdk 26`) | Pending | Pending | Uses app-scoped external storage (`getExternalFilesDir`); requires runtime test on API 26–28 |
| **Android 10–15 (API 29–35) MediaStore `IS_PENDING` Export** | Compiled (`targetSdk 35`) | Pending | Pending | Uses `MediaStore` with `IS_PENDING=1 → 0`; requires runtime test on API 29–35 |
| **APK Build, Alignment, Signature V2/V3 & Upgrade Compatibility** | Verified (`apksigner`) | Pending | Pending | `v1.0.1-release.apk` verified with identical cert fingerprint to `v1.0.0` (`62c0a8ca...`) |
