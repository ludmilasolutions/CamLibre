# CamLibre — Security Report (v1.0.1)

## 1. Security Posture Summary
CamLibre v1.0.1 operates **100% locally** with zero advertisements, zero third-party analytics/telemetry SDKs, and zero mandatory cloud backends. All device credentials are stored exclusively on-device using authenticated encryption backed by **Android Keystore**.

## 2. Controls Implemented in Mission 00

| Domain | Control Implemented | Verification |
| --- | --- | --- |
| **Credential Storage at Rest** | `SecureCredentialCipher` (`AndroidKeyStore`, AES-256-GCM, 12-byte random IV, 128-bit auth tag). Plaintext `password` field removed from persisted schema (`schemaVersion=2`, `passwordEnc="v2:..."`). | Automated JVM unit tests (`testAesGcmRoundTripAndTamperDetection`, `testLegacyPlaintextMigration`). |
| **Keystore Resilience** | Transient Keystore failures do not wipe or downgrade profiles; raw encrypted blobs are preserved until Keystore recovers or the user re-enters the password. | Automated test (`testKeystoreErrorPreservesStoredProfiles`). |
| **Backup & Extraction** | `android:allowBackup="false"`, `res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml` excluding `camlibre_prefs.xml` from cloud backup and device transfer. | Verified in `AndroidManifest.xml` & compiled APK resources. |
| **Credential Redaction** | `UrlSanitizer` strips `user:pass@` from URLs on save, masks subtitles (`***@`), and scrubs passwords, `Authorization:` headers, and Digest responses from errors and diagnostic exports. | Automated test (`testUrlSanitizerAndDiagnosticRedaction`). |
| **HTTP Redirect Safety** | `MjpegClient` disables automatic redirects and blocks cross-host redirects and HTTPS→HTTP downgrades so Basic credentials cannot be exfiltrated. | Automated loopback mock HTTP server test (`testMockHttpCrossHostRedirectBlocked`). |
| **Auth Respect & Anti-Lockout** | Both `RtspClient` (`401`/`403`) and `V380Client` (`1011`/`1012`/`1018`) halt permanently on auth rejection instead of retrying aggressively. No auth bypass or credential brute-forcing exists. | Automated loopback mock server tests (`testMockRtspServer401StopsImmediately`, `testMockV380ServerWrongPassword1012Stops`). |
| **LAN Discovery Scope** | `NetworkScanner` strictly checks active RFC 1918 private LAN interfaces, respects actual subnet prefix length (clamped ≤ 510 hosts), and refuses public IPs. | Automated test (`testSubnetHostCalculationAndClamping`, `testV380DiscoveryParserAndOnvif`). |
| **Build & Signing Hygiene** | All hardcoded signing passwords removed from `build.sh`; release builds require explicit environment variables and refuse to regenerate missing production keystores. | Automated secret scan + release guard test in `scripts/run-qa.sh`. |

## 3. Inherent Limitations of Legacy IP Camera Protocols
- **V380 LAN (TCP 8800), RTSP (TCP 554), and HTTP/MJPEG** are legacy protocols that transmit video/audio in cleartext over the local Wi-Fi network.
- `res/xml/network_security_config.xml` keeps cleartext permitted to support arbitrary RFC 1918 LAN IP cameras (Android's XML config does not support CIDR ranges).
- **Mitigation:** CamLibre displays an explicit warning in the camera editor advising users to connect only on trusted local Wi-Fi networks, warns if a non-private host is configured, and never sends camera credentials to any external server.
- **Encrypted V380 Pro Firmwares:** Newer V380 Pro firmwares encrypt LAN streams with proprietary vendor keys. CamLibre intentionally does **not** attempt to defeat vendor encryption; it detects non-Annex-B payloads cleanly and informs the user.

## 4. Secret Scan Result
- Tracked files checked for `.jks`, `.keystore`, `.p12`, `.pem`, `.key`, private key headers, and hardcoded signing passwords: **0 findings**.
- Preserved release keystore exists strictly outside the Git repository (`/home/antigravity/.camlibre-backup/camlibre-release.jks`, mode `0600`).
