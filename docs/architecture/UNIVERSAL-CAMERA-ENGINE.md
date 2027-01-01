# CamLibre — Universal Camera Engine 2.0 Architecture

**Versión:** `v1.1.0` (`versionCode=3`)  
**Plataforma:** Android nativo (Java 11 bytecode, `minSdk 26` / Android 8.0 – `targetSdk 35` / Android 15)  
**Principios:** Zero Cost First (USD 0), Local-First, Privacy-First, cero dependencias externas de terceros, sin telemetría ni nube obligatoria.

---

## 1. Evolución arquitectónica: v1.0.1 vs v1.1.0

En `v1.0.1` (Mission 00), `StreamActivity` y `MainActivity` instanciaban y coordinaban directamente `V380Client`, `RtspClient` y `MjpegClient`, acoplando la lógica de interfaz a cada protocolo.

En `v1.1.0` (Mission 01), se introduce **Universal Camera Engine 2.0**, desacoplando por completo la interfaz Android de los protocolos de red y transporte multimedia:

```
┌─────────────────────────────────────────────────────────────────────────┐
│                          Capa UI Android                                │
│   MainActivity  •  StreamActivity  •  SmartOnboardingController         │
│   (Sin acoplamiento directo a protocolos; controles regidos por caps)   │
└───────────────────────────────┬─────────────────────────────────────────┘
                                │
                                ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                       CameraEngine (Facade)                             │
│  ┌─────────────────────────┐  ┌───────────────────────────────────────┐ │
│  │  CameraConnectionManager │  │       CameraCompatibilityRegistry     │ │
│  │  (Multi-session Map,    │  │       (21 familias clasificadas)      │ │
│  │   protocol selection,   │  └───────────────────────────────────────┘ │
│  │   no fallback on 401)   │                                            │
│  └────────────┬────────────┘  ┌───────────────────────────────────────┐ │
│               │               │       CameraDiscoveryManager          │ │
│               ▼               │       (Multi-LAN, XXE-safe ONVIF,     │ │
│  ┌─────────────────────────┐  │        5 niveles de confianza)        │ │
│  │      CameraSession      │  └───────────────────────────────────────┘ │
│  │  • ConnectionStateMachine (12 estados)                               │ │
│  │  • SessionDiagnostics (sanitizado)                                   │ │
│  │  • MediaPipeline (HardwareVideoDecoder + ADPCM + G.711)              │ │
│  └────────────┬────────────┘                                            │
│               │  CameraProfileRegistry                                  │
│               ▼                                                         │
│  ┌───────────────────────────────────────────────────────────────────┐  │
│  │                 ProtocolAdapter (Extensible SPI)                  │  │
│  ├──────────────┬──────────────┬──────────────┬──────────────────────┤  │
│  │ OnvifAdapter │ RtspAdapter  │ V380Adapter  │    MjpegAdapter      │  │
│  │ (ONVIF 1.0)  │ (RTSP/RTSPS) │ (V380 LAN)   │ (HTTP/HTTPS MJPEG)   │  │
│  └──────────────┴──────────────┴──────────────┴──────────────────────┘  │
└─────────────────────────────────────────────────────────────────────────┘
```

---

## 2. Componentes del motor (`com.camlibre.app.engine`)

| Componente | Responsabilidad |
|---|---|
| `CameraEngine` | Fachada singleton que registra los 5 adaptadores (`ONVIF`, `RTSPS`, `RTSP`, `V380`, `MJPEG`), `CameraConnectionManager` y `CameraCompatibilityRegistry`. |
| `CameraProtocol` | Enumeración de protocolos con `preferenceRank` (prioriza protocolos estándar y cifrados: `RTSPS` > `ONVIF` > `RTSP` > `V380` > `MJPEG`). |
| `ProtocolAdapter` | Contrato uniforme `probe(profile, timeoutMs)` y `startStream(profile, preferMainStream, sink)` más `StreamHandle` para PTZ, presets, luz y cambio de stream. |
| `CameraCapabilities` | Declaración de 15 capacidades reales (`video`, `audio`, `twoWayAudio`, `ptz`, `zoom`, `presets`, `snapshots`, `recording`, `lightControl`, `qualitySelection`, `secondaryStream`, `events`, `configuration`, `authentication`, `secureTransport`). **La UI solo renderiza controles soportados.** |
| `ConnectionState` & `ConnectionStateMachine` | Máquina de estados thread-safe con los 12 estados requeridos (`IDLE`, `DISCOVERING`, `CONNECTING`, `AUTHENTICATING`, `NEGOTIATING`, `BUFFERING`, `STREAMING`, `RECONNECTING`, `DISCONNECTED`, `AUTH_FAILED`, `UNSUPPORTED`, `ERROR`) e historial de transiciones para diagnóstico. |
| `CameraConnectionManager` | Gestor centralizado con mapa concurrente por `cameraId` (preparado para multicámara en Mission 03), prevención de sesiones duplicadas, preferencia por `lastSuccessfulProtocol` y **prohibición estricta de cambiar de protocolo ante `AUTH_FAILED` o `CERTIFICATE_ERROR`**. |
| `CameraSession` | Unidad aislada por cámara que conecta `ProtocolAdapter.StreamHandle`, `MediaPipeline`, `ConnectionStateMachine` y `SessionDiagnostics`. |
| `MediaPipeline` | Orquesta `HardwareVideoDecoder` (H.264/H.265 + grabación MP4), `AdpcmAudioPlayer` (V380 IMA-ADPCM), `G711AudioPlayer` (RTSP/ONVIF PCMA/PCMU) y bitmaps MJPEG bajo una única API. |
| `CameraProfileRegistry` | Registro dinámico de `ProtocolAdapter` por `CameraProtocol`. |
| `StreamDescriptor` | Metadatos de un stream descubierto/negociado (token, URI, snapshot URI, códecs video/audio, resolución, FPS, bitrate, stream principal/secundario). |
| `ProbeResult` | Resultado tipado de sondeo de conectividad y capacidades para onboarding y descubrimiento autenticado. |
| `CameraError` | Clasificación estructurada en 13 códigos con mensajes comprensibles para el usuario y detalles técnicos sanitizados. |

---

## 3. Extensibilidad para nuevos protocolos

Incorporar un protocolo nuevo en futuras misiones (por ejemplo WebRTC local o perfiles ONVIF adicionales) requiere únicamente:
1. Añadir el valor en `CameraProtocol`.
2. Implementar `ProtocolAdapter` declarando sus `CameraCapabilities` reales.
3. Registrarlo en `CameraEngine` (`profileRegistry.register(...)`).

**No se requiere modificar `MainActivity` ni `StreamActivity`.**

---

## 4. Compatibilidad hacia atrás de perfiles (`CameraProfile`)

El esquema JSON v2 (`CURRENT_SCHEMA_VERSION = 2`) extiende `CameraProfile` con campos opcionales (`onvifEndpoint`, `secondaryStreamUrl`, `snapshotUrl`, `profileToken`, `manufacturer`, `model`, `firmwareVersion`, `lastSuccessfulProtocol`, `verifiedCapabilities`), preservando 100% la lectura y migración sin pérdidas de perfiles creados en `v1.0.0` (texto plano migrado automáticamente a AES-256-GCM) y `v1.0.1`.
