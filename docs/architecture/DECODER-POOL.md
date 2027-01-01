# CamLibre — Decoder Pool & Surface Registry

## 1. Problema que resuelve

En Android (especialmente en SoCs MediaTek, Exynos y Snapdragon de gama media/baja), exceder la cantidad real de instancias hardware de `MediaCodec` provoca excepciones `CodecException` (`ERROR_INSUFFICIENT_RESOURCE`), congelamiento de la pantalla o cierre abrupto del proceso de medios (`mediaserver`). Además, durante rotaciones o recreaciones de cuadrícula, un `Surface` destruido puede recibir callbacks tardíos de sesiones anteriores.

## 2. `DecoderPool` (`com.camlibre.app.multicam.DecoderPool`)

### Políticas implementadas

- **Capacidad acotada dinámicamente:** Sincronizada con `ResourceBudget.maxHardwareDecoders`.
- **Aislamiento estricto:** Nunca se comparte una instancia `MediaCodec` entre streams incompatibles. Cada `Lease` pertenece exclusivamente a una `cameraId` y `codecMime` (`video/avc`, `video/hevc`).
- **Desalojo por prioridad con protección de grabaciones:** Si el pool está lleno y llega una cámara de mayor prioridad (por ejemplo, foco o PTZ), se desaloja únicamente la cámara de menor prioridad cuya bandera `recordingProtected == false`. Una cámara con grabación manual activa **nunca** es desalojada por una cámara de vista previa normal.
- **Guardia anti-bucle de fallos (`MAX_CONSECUTIVE_FAILURES = 3`):** Si `recordCreationFailure(cameraId)` se registra 3 veces consecutivas:
  1. Se reduce el límite de capacidad del pool en 1 (sin bajar de 1).
  2. La cámara queda bloqueada temporalmente (`AcquireResult.denied("Decodificador pausado tras 3 fallos consecutivos")`), impidiendo bucles infinitos de creación/destrucción de `MediaCodec`.
  3. Se muestra el estado `RESOURCE_LIMITED` al usuario en lugar de congelar la UI.

## 3. `SurfaceRegistry` (`com.camlibre.app.multicam.SurfaceRegistry`)

Cada vez que una `SurfaceView` crea o reemplaza su `Surface` para una `cameraId`, `SurfaceRegistry.bind(cameraId, surface)` asigna un número de generación monolíticamente creciente (`AtomicInteger`).

- `isCurrentGeneration(cameraId, generation)` verifica si un callback asíncrono corresponde a la superficie vigente.
- `unbind(cameraId, generation)` **solo** elimina el vínculo si la generación coincide, evitando que la destrucción tardía de una superficie vieja borre una superficie nueva tras una rotación de pantalla.

## 4. Limitaciones de verificación

- La lógica de leases, desalojo respetuoso con grabaciones, guardia de 3 fallos y protección generacional de `SurfaceRegistry` están 100% verificadas en JVM (`Mission03MultiCamTests` suites 04 y 05).
- El comportamiento real de instancias concurrentes de `MediaCodec` por chipset depende de drivers OEM y permanece pendiente de certificación en hardware físico Android (`ANDROID_RUNTIME_BLOCKED`).
