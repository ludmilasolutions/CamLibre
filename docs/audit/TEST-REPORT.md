# CamLibre — QA Test Report (v1.0.1)

- **Branch:** `antigravity/mission-00-stability-security`
- **Runner:** `./scripts/run-qa.sh`
- **Toolchain:** OpenJDK `21.0.13`, Android SDK `platforms/android-35`, `build-tools/35.0.0`

## 1. Automated Verification Summary

| Check | Status | Details |
| --- | :---: | --- |
| Secret & Keystore Scan | **PASS** | 0 tracked private keys, 0 hardcoded passwords |
| Static Compilation (`javac --release 11 -Xlint:all,-serial`) | **PASS** | 0 errors, 0 warnings across all production and test sources |
| Release Signing Env Guard (`build.sh --mode release` without env) | **PASS** | Exits non-zero as expected; refuses auto-regeneration |
| JVM Unit & Mock-Server Integration Tests | **PASS (22/22)** | All 22 suites passed (see breakdown below) |
| Debug APK Build & `apksigner verify` | **PASS** | `CamLibre-v1.0.1-debug.apk`, 91,490 bytes, V2+V3 verified |
| Release APK Build & `apksigner verify` (original key) | **PASS** | `CamLibre-v1.0.1-release.apk`, 91,490 bytes, cert SHA-256 identical to v1.0.0 |
| Android Emulator / Instrumented Tests | **NOT EXECUTED** | No Android emulator binary or AVD system image installed in this Linux VM |
| Physical Camera Hardware Tests | **NOT EXECUTED** | Remote cloud VM has no access to user's physical Wi-Fi LAN or KEUB GXF-59 camera |

## 2. Executed Test Suites (22/22 Passed)

1. `testAesGcmRoundTripAndTamperDetection` — AES-256-GCM encryption, random IV uniqueness, GCM auth tag tamper rejection.
2. `testLegacyPlaintextMigration` — Lossless v1→v2 migration of plaintext passwords and embedded URL credentials.
3. `testKeystoreErrorPreservesStoredProfiles` — Non-destructive handling of transient Keystore outages.
4. `testUrlSanitizerAndDiagnosticRedaction` — URL credential masking, RFC 1918 host validation, diagnostic report secret scrubbing.
5. `testV380AuthRoundTrip` — Classic (32B) and extended v31 (64B) double AES-128-ECB password encryption round-trip.
6. `testV380Packets` — Binary field offsets for `1167`, `301`, `303` packets.
7. `testV380CodecDetection` — H.264 vs H.265 NAL detection and rejection of high-entropy/null payloads.
8. `testRtspSdpAndDigestQop` — H.264 SDP parsing, malformed/audio-only SDP rejection, RFC 2069 & RFC 2617 `qop=auth` Digest auth.
9. `testRtpDepacketizerH264AndH265AndPacketLoss` — FU-A reassembly and discard of fragmented frames on RTP sequence gap.
10. `testRtpDepacketizerMemoryCap` — Safe abort of unclosed FU-A exceeding 4 MB limit.
11. `testMjpegBoundsAndRedirectPolicy` — Dimension limit (>4096 rejected), downsampling (>1920), cross-host & HTTPS→HTTP redirect blocking.
12. `testMjpegBoundedStreamLimit` — Bounded stream reader overflow protection.
13. `testV380DiscoveryParserAndOnvif` — V380 UDP parser (preserving camera IP over gateway IP, rejecting public IPs) and ONVIF `XAddrs` parsing.
14. `testSubnetHostCalculationAndClamping` — Real `/24`, `/26`, `/16`-clamped subnet host math and public IP rejection.
15. `testAnnexBSplitterAndKeyFrames` — 3-byte and 4-byte Annex-B splitting and IDR detection.
16. `testMp4IntegrityChecker` — ISO-BMFF validation of complete MP4 (`ftyp`+`mdat`+`moov`) vs interrupted MP4 missing `moov`.
17. `testAdpcmAudioBounds` — IMA-ADPCM 8kHz decoding and decoder state reset.
18. `testMockRtspServerHappyPathAndDisconnect` — Real TCP loopback RTSP server (`OPTIONS`→`DESCRIBE`→`SETUP`→`PLAY`→RTP IDR).
19. `testMockRtspServer401StopsImmediately` — Real TCP loopback RTSP 401 verifying zero retry loops.
20. `testMockV380ServerHappyPathAndCancel` — Real TCP loopback V380 server (`1167`→`1168`, `301`→`401`, `303`→`0x7f` H.264 frame + clean cancel).
21. `testMockV380ServerWrongPassword1012Stops` — Real TCP loopback V380 `1012` verifying permanent stop.
22. `testMockHttpCrossHostRedirectBlocked` — Real TCP loopback HTTP `302` cross-host redirect blocked without credential leakage.

## 3. Environment Limitations Declared Transparently
- **`AndroidKeyStore` hardware provider:** Tested via injectable `KeyProvider` using standard JCA `AES/GCM/NoPadding` on JDK 21; real hardware-backed `AndroidKeyStore` execution must be smoke-tested on an Android 8–15 device.
- **`MediaCodec`, `MediaMuxer`, `PixelCopy`, `AudioTrack`, `MediaStore`:** Compiled against `android-35` and verified via unit tests for NAL splitting, MP4 box parsing, and ADPCM decoding; live rendering and gallery export require verification on a physical Android device or emulator.
- **`ffprobe`/`ffmpeg`:** Not installed on this VM; MP4 container verification used our pure-Java ISO-BMFF atom validator (`Mp4IntegrityChecker`).
