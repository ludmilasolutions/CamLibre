# CamLibre — Device Lab & Simulator Guide (Fase K)

**Ubicación:** [`tests/lab/DeviceLabSimulators.java`](../tests/lab/DeviceLabSimulators.java)  
**Ejecución automatizada:** [`./scripts/run-qa.sh`](../scripts/run-qa.sh) (invocado también por GitHub Actions CI)  
**Costo operativo:** USD 0 — 100% local en loopback (`127.0.0.1` y `[::1]`), sin cámaras externas ni material privado.

---

## 1. Propósito del laboratorio

El Device Lab permite validar regresiones de protocolos, seguridad, autenticación, recuperación ante errores y fugas de hilos/memoria de forma determinista y reproducible sin depender permanentemente de hardware físico.

Todas las pruebas utilizan **fixtures sintéticos** (paquetes Annex-B sintéticos H.264/H.265, muestras G.711 sintéticas, JPEG sintético `SOI..EOI` y certificados TLS efímeros generados en tiempo de ejecución y eliminados al cerrar).

---

## 2. Simuladores incluidos

| Simulador | Modos soportados | Qué verifica |
|---|---|---|
| `MockOnvifServer` | `NORMAL`, `REQUIRE_DIGEST`, `AUTH_401_ALWAYS`, `SOAP_NOT_AUTHORIZED`, `XXE_ATTACK`, `UNTRUSTED_XADDR`, `MALFORMED_XML`, `SLOW_TIMEOUT` | `GetSystemDateAndTime`, `GetDeviceInformation`, `GetServices`, `GetCapabilities`, `GetProfiles` (principal H.264 + secundario H.265), `GetStreamUri`, `GetSnapshotUri`, PTZ (`GetStatus`, `ContinuousMove`, `RelativeMove`, `AbsoluteMove`, `Stop`, `GetPresets`, `GotoPreset`), WS-Security + Digest, defensa XXE/DTD, bloqueo de `XAddr` externo y timeouts acotados. |
| `MockRtspServer` | `H264_PCMA`, `H265_PCMU`, `PACKET_LOSS_RECOVERY`, `RESOLUTION_CHANGE`, `AUTH_401`, IPv4 & **IPv6 (`[::1]`)** | Handshake RTSP/TCP completo, RTP intercalado video (`0-1`) + audio G.711 (`2-3`), detección y descarte de fragmentos FU-A corruptos por pérdida de paquetes, recuperación en keyframe IDR, actualización de SPS/PPS en vuelo y detención inmediata ante `401`. |
| `MockMjpegServer` | `MULTIPART_MJPEG`, `SNAPSHOT_JPEG`, `REQUIRE_DIGEST`, `CROSS_HOST_REDIRECT`, `AUTH_401` | Streams `multipart/x-mixed-replace` estilo ESP32-CAM, snapshots `image/jpeg`, autenticación HTTP Digest, bloqueo de redirecciones a hosts externos y rechazo de 401. |
| `MockV380Server` | `HAPPY_H264_PTZ`, `WRONG_PASSWORD_1012`, `ENCRYPTED_FIRMWARE_0X9C` | Handshake binario V380 (`1167 -> 1168`, `301 -> 401`, `303`), lectura de capacidad real `hasPtz`, rechazo permanente en código `1012` y clasificación `FIRMWARE_UNSUPPORTED` ante cabecera cifrada `0x9c`. |
| `MockUntrustedTlsServer` | Certificado RSA-2048 autofirmado efímero generado con `keytool` | Verifica que `OnvifClient` (`https://`), `RtspClient` (`rtsps://`) y `MjpegClient` (`https://`) **rechazan activamente** certificados no confiables con `CERTIFICATE_ERROR` en lugar de aceptarlos silenciosamente. |

---

## 3. Cómo ejecutar el Device Lab localmente

```bash
chmod +x build.sh scripts/run-qa.sh
./scripts/run-qa.sh
```

El comando compila el APK debug (`-Xlint:all`), verifica el escaneo de secretos, compila `tests/lab/*.java` y ejecuta las **38 suites QA** (22 de regresión de Mission 00 + 16 del Universal Camera Engine & Device Lab).
