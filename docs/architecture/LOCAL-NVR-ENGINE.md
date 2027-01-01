# CamLibre — Local NVR Engine 1.0 Architecture (v1.4.0)

## 1. Visión general

**CamLibre Local NVR Engine 1.0** (`com.camlibre.app.nvr`) convierte a CamLibre en una plataforma local de grabación, indexación, recuperación y reproducción histórica de cámaras IP y Wi-Fi autorizadas, sin nube obligatoria, sin dependencias externas y con prioridad absoluta en la integridad de los datos.

## 2. Principios arquitectónicos

- **Desacoplamiento total entre transporte, decodificación, grabación y reproducción:** `SegmentWriter` remultiplexa unidades de acceso H.264/H.265 directamente a MP4 sin requerir un `Surface` ni ocupar un decodificador `MediaCodec` cuando la cámara graba sin renderizado.
- **Aislamiento por cámara:** Cada cámara posee su propia `ActiveRecordingSession`, archivo temporal y registro en SQLite. Un fallo de red o disco (`ENOSPC`) en una cámara detiene limpiamente únicamente esa sesión sin interrumpir las demás.
- **Cero sesiones duplicadas:** `RecordingPolicyEngine` impide abrir dos grabaciones simultáneas sobre la misma cámara (por ejemplo, grabación manual mientras corre una programación activa).
- **Integridad primero:** Finalización atómica en 11 pasos (`SegmentFinalizer`) donde el archivo temporal **jamás** se elimina hasta validar `ftyp + moov + mdat`, publicar atómicamente y confirmar el índice SQLite.
- **Preparación limpia para Mission 05 (`com.camlibre.app.nvr.ai.Mission05Contracts`):** Interfaces extensibles de eventos locales (`DetectionEvent`, `RecordingEventSource`, `EventTimelineRepository`, `EventRecordingPolicy`, `FrameAnalysisProvider`) sin modelos descargados, sin detectores ficticios y prohibiendo explícitamente reconocimiento facial o identificación biométrica.

## 3. Mapa de componentes

```mermaid
flowchart TD
    UI["RecordingsSectionController & PlaybackActivity"] --> NVR["LocalNvrEngine"]
    NVR --> POL["RecordingPolicyEngine"]
    NVR --> SCH["RecordingScheduler"]
    NVR --> WR["SegmentWriter (Direct Remux H.264/H.265)"]
    NVR --> FIN["SegmentFinalizer (Atomic 11-step)"]
    NVR --> REC["RecordingRecoveryManager"]
    NVR --> IDX["RecordingIndexRepository -> RecordingDatabase (SQLite WAL)"]
    NVR --> TL["RecordingTimelineEngine"]
    NVR --> PB["PlaybackEngine"]
    NVR --> ST["StorageBudgetManager + StorageForecastEngine"]
    NVR --> RET["RetentionPolicyManager + ProtectedRecordingManager"]
    NVR --> EXP["RecordingExportManager + CamLibreFileProvider"]
    NVR --> FGS["ForegroundRecordingService (dataSync)"]
    NVR --> SRM["Smart Resource Manager 2.0"]
```

## 4. Limitaciones honestas (teléfono Android vs NVR dedicado)

Un teléfono Android no equivale a un NVR de escritorio con alimentación permanente y disco de vigilancia 24/7: Android aplica políticas Doze, límites térmicos, restricciones de Foreground Service (API 31–35) y desgaste de memoria flash. CamLibre respeta todas esas restricciones del sistema, nunca intenta evadir Doze ni solicita exclusión de batería por defecto, y documenta/informa cada interrupción al usuario.
