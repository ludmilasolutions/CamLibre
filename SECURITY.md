# Security Policy

## Supported Versions

| Version | Supported | Notes |
| --- | :---: | --- |
| `1.0.1` (RC) | Yes | Keystore AES-256-GCM credentials, hardened signing, no backups |
| `1.0.0` | No (upgrade recommended) | Stored passwords in plaintext `SharedPreferences`; upgrade to `1.0.1` for automatic migration |

## Scope & Ethical Use
- CamLibre is built **exclusively** for managing IP cameras that you own or are expressly authorized to operate on your local Wi-Fi network.
- CamLibre respects device authentication and vendor firmware encryption. It does **not** include authentication bypasses, credential brute-forcing, or decryption of proprietary encrypted vendor streams.

## Security Advisories for Legacy LAN Protocols
Standard IP camera protocols (**V380 LAN TCP 8800**, **RTSP TCP 554**, **HTTP/MJPEG**) transmit streams without TLS encryption on the local network:
- Always operate CamLibre on a **trusted, WPA2/WPA3-protected local Wi-Fi network**.
- Avoid exposing unencrypted camera ports directly to the public internet (use a trusted VPN such as WireGuard if remote access is required).
- Set strong, unique device passwords on every camera.

## Reporting a Vulnerability
If you discover a security vulnerability in CamLibre, please open a private security advisory on GitHub or report it responsibly via the repository maintainer without disclosing active device credentials. Include reproduction steps and affected file/version details.
