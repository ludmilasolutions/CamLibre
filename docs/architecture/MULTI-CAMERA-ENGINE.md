# CamLibre — Multi-Camera Engine Architecture (v1.3.0)

## 1. Propósito y principios de diseño

El **Multi-Camera Engine** de CamLibre (`com.camlibre.app.multicam`) extiende el Universal Camera Engine 2.0 (Mission 01) para permitir el monitoreo simultáneo de múltiples cámaras IP y WiFi en un solo centro de comando, preservando aislamiento estricto por cámara, determinismo de recursos y cero dependencias externas.

### Invariantes obligatorias

1. **Una sesión lógica por cámara (`CameraProfile.id`):** `MultiCameraManager` mantiene un único mapa concurrente `managedSessions` indexado por `cameraId`. Nunca se abren dos conexiones simultáneas a la misma cámara desde la cuadrícula.
2. **Aislamiento total de errores:** Si una cámara falla (por ejemplo HTTP/RTSP `401 Unauthorized`, timeout o certificado TLS inválido), únicamente esa posición transiciona a `AUTH_ERROR` o `DISCONNECTED`. Las demás cámaras de la cuadrícula continúan activas sin interrupción.
3. **Estados honestos (`MultiCameraTileState`):** Una tarjeta **nunca** muestra `LIVE` con capturas almacenadas, vistas previas estáticas o streams pausados. `LIVE` se emite exclusivamente tras `onFirstFrameRendered` o recepción de un frame MJPEG real en la generación actual.
4. **Teardown determinista:** Al cambiar a segundo plano (`onStop`), abandonar la pestaña de monitoreo, entrar a Focus Mode (`StreamActivity`) o cerrar la aplicación (`onDestroy`), `pauseAllForBackgroundOrFocus()` / `shutdown()` cancela tareas pendientes en `StreamScheduler`, detiene sesiones, libera leases en `DecoderPool` y silencia `MultiCameraAudioManager`.

## 2. Componentes implementados

| Componente | Archivo | Responsabilidad |
|---|---|---|
| `MultiCameraManager` | `app/src/main/java/com/camlibre/app/multicam/MultiCameraManager.java` | Orquestador central de cuadrícula, planificación de presupuesto, ciclo de vida de sesiones y callbacks aislados por cámara. |
| `MultiCameraTileState` | `app/src/main/java/com/camlibre/app/multicam/MultiCameraTileState.java` | Máquina de estados de cada tile (`LIVE`, `CONNECTING`, `BUFFERING`, `RECONNECTING`, `DISCONNECTED`, `PAUSED`, `PREVIEW`, `RESOURCE_LIMITED`, `AUTH_ERROR`, `UNSUPPORTED`). |
| `MonitoringLayout` | `app/src/main/java/com/camlibre/app/multicam/MonitoringLayout.java` | Geometría responsiva (vertical/horizontal) para 1, 2, 4, 6, 9 y 16 posiciones visuales. |
| `MonitoringGroupRepository` | `app/src/main/java/com/camlibre/app/multicam/MonitoringGroupRepository.java` | Persistencia local JSON de grupos/escenas con ordenamiento, favoritos, limpieza automática de cámaras borradas y borrado no destructivo. |
| `DecoderPool` | `app/src/main/java/com/camlibre/app/multicam/DecoderPool.java` | Control centralizado de instancias de decodificación, desalojo por prioridad respetando grabaciones y guardia anti-bucle de fallos. |
| `SurfaceRegistry` | `app/src/main/java/com/camlibre/app/multicam/SurfaceRegistry.java` | Registro generacional de `Surface` por cámara para descartar callbacks obsoletos tras rotaciones o recreaciones de vistas. |
| `StreamPriorityManager` | `app/src/main/java/com/camlibre/app/multicam/StreamPriorityManager.java` | Ranking determinista de 6 niveles para asignar recursos y calidad. |
| `AdaptiveQualityController` | `app/src/main/java/com/camlibre/app/multicam/AdaptiveQualityController.java` | Selección de stream principal/secundario real con histéresis de 10 s y protección de grabaciones activas. |
| `StreamScheduler` | `app/src/main/java/com/camlibre/app/multicam/StreamScheduler.java` | Inicio escalonado (180 ms/slot), backoff exponencial con jitter ±20% y bloqueo absoluto de reintentos ante errores de autenticación/TLS/firmware. |
| `ConnectionHealthMonitor` | `app/src/main/java/com/camlibre/app/multicam/ConnectionHealthMonitor.java` | Registro de métricas reales por sesión (TTFF, FPS, bitrate, bytes estimados, reconexiones, detección de stream congelado >12 s). |
| `MultiCameraAudioManager` | `app/src/main/java/com/camlibre/app/multicam/MultiCameraAudioManager.java` | Audio selectivo de una sola cámara por vez (todas silenciadas al iniciar) con `AudioFocus` nativo Android. |

## 3. Flujo de datos y control

```mermaid
flowchart TD
    UI["MonitoringSectionController (Tab Monitoreo)"] --> MCM["MultiCameraManager"]
    MCM --> PROFILER["DeviceCapabilityProfiler"]
    MCM --> BUDGET["ResourceBudgetManager"]
    MCM --> THERMAL["ThermalProtectionManager"]
    MCM --> PRIO["StreamPriorityManager (6 niveles)"]
    MCM --> QUAL["AdaptiveQualityController (10s histéresis)"]
    MCM --> POOL["DecoderPool"]
    MCM --> SURF["SurfaceRegistry (generacional)"]
    MCM --> SCHED["StreamScheduler (stagger + backoff)"]
    MCM --> AUDIO["MultiCameraAudioManager (1 fuente / silencio)"]
    MCM --> HEALTH["ConnectionHealthMonitor"]
    MCM --> CONN["CameraConnectionManager (Universal Engine 2.0)"]
    CONN --> PROTO["ONVIF / RTSP / RTSPS / V380 / MJPEG Adapters"]
```

## 4. Transición a Focus Mode (`StreamActivity`)

Al tocar **Enfocar pantalla completa** desde un tile:
1. `MonitoringSectionController` pausa todas las sesiones activas de la cuadrícula (`pauseAllForBackgroundOrFocus()`) para liberar decodificadores hardware y ancho de banda LAN antes de lanzar `StreamActivity`.
2. Se pasan `EXTRA_CAMERA_ID` y `EXTRA_GROUP_CAMERA_IDS` al reproductor individual.
3. En `StreamActivity`, los botones `◀` / `▶` permiten alternar entre cámaras del grupo cerrando primero la sesión actual (`stopEverything(true)`) antes de abrir la siguiente (cero conexiones duplicadas).
4. Al volver a `MainActivity`, la distribución y el grupo seleccionado se conservan intactos.

## 5. Estado de verificación

- **Arquitectura implementada:** Completa en Java nativo sin dependencias externas.
- **Verificación automatizada (JVM + Device Lab loopback):** 16/16 suites Mission 03 + 50/50 regresión M00/M01/M02 aprobadas.
- **Validación en Android real (`MediaCodec` hardware):** `ANDROID_RUNTIME_BLOCKED` en el servidor CI sin KVM; requiere prueba física mediante `docs/HARDWARE-VALIDATION.md` y `scripts/android-runtime-validate.sh`.
