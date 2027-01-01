# CamLibre — Intelligent Storage Manager & Forecast Engine (Fases N, O & R)

## 1. `StorageBudgetManager`

- **Almacenamiento acotado (Scoped Storage):** CamLibre almacena segmentos NVR y exportaciones bajo `getExternalFilesDir(DIRECTORY_MOVIES)/CamLibre/` y temporales bajo `getCacheDir()/nvr_temp/`. **Nunca** solicita `MANAGE_EXTERNAL_STORAGE` ni toca archivos ajenos a CamLibre.
- **Presupuestos configurables:** `1 GB`, `5 GB` (predeterminado), `10 GB`, `25 GB`, `50 GB` o personalizado.
- **Validación contra capacidad real (`clampBudgetToRealDevice`):** reserva siempre un piso mínimo de espacio libre para Android (`MIN_RESERVED_FREE_BYTES = 256 MB`) y nunca permite que CamLibre reserve más del 80% de la capacidad total del teléfono.
- **Contención de rutas y seguridad:** `isPathInsideDirectory(rootDir, target)` valida rutas canónicas (`getCanonicalPath()`) para neutralizar path traversal (`../`) y enlaces simbólicos; `isSafeLocalUri(uri)` valida esquemas locales permitidos.

## 2. `StorageForecastEngine` (Fase O)

Calcula estimaciones de consumo por hora, por día, por semana y días restantes de autonomía **exclusivamente a partir de segmentos `COMPLETED` reales** con tamaño y duración > 0:
- Aplica margen conservador **+15%** para absorber picos VBR (ruido IR nocturno, movimiento).
- Clasifica explícitamente la confiabilidad de la cifra:
  - `MEASURED`: ≥ 3 segmentos completados y ≥ 60 s de muestra real.
  - `ESTIMATED`: 1–2 segmentos completados.
  - `UNAVAILABLE`: sin segmentos completados (nunca fabrica bitrates inventados).

## 3. Exportación sin pérdida (`RecordingExportManager`)

- **Segmento completo:** copia directa verificada vía `.export.tmp` + `fsync` + `Mp4IntegrityChecker`.
- **Intervalo temporal:** remultiplexación nativa `MediaExtractor` + `MediaMuxer` ajustada al keyframe anterior (`SEEK_TO_PREVIOUS_SYNC`), devolviendo `actualStartMs`/`actualEndMs` reales.
- **Cancelación y no-mutación:** cancelación inmediata con limpieza del staging; nunca modifica ni borra la grabación original.
- **Compartición segura (`CamLibreFileProvider`):** `ContentProvider` propio sin dependencias externas, estrictamente de solo lectura (`exported="false"`, `grantUriPermissions="true"`), evitando `FileUriExposedException` en Android 8–15.
