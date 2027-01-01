# CamLibre — Local Recording Database (SQLite WAL — Fase J)

## 1. Diseño general

`RecordingDatabase` extiende `android.database.sqlite.SQLiteOpenHelper` (cero dependencias externas, cero servidores externos), habilita `PRAGMA foreign_keys = ON` y modo `WAL` (`enableWriteAheadLogging()`) para resistencia a cierres inesperados.

- **Nombre de archivo:** `camlibre_nvr_index.db` (almacenamiento privado de la app, excluido de backups por `allowBackup="false"`).
- **Versión de esquema:** `SCHEMA_VERSION = 1` con migraciones no destructivas.
- **Privacidad absoluta:** la base de grabaciones **jamás** almacena contraseñas de cámaras, tokens de autenticación ni blobs binarios de video.

## 2. Entidades (12 tablas normalizadas)

1. `recording_sessions` — Sesiones lógicas de grabación por cámara y motivo de finalización.
2. `recording_segments` — Segmentos MP4 (índices compuestos `(camera_id, start_ms DESC)` y `(state, protected_flag)`).
3. `recording_schedules` — Programaciones semanales recurrentes y estado de última evaluación.
4. `recording_policies` — Políticas por cámara (modo, duración de segmento, audio, batería/térmica).
5. `recording_events` — Eventos reales asociados a segmentos (preparada para Mission 05).
6. `recording_bookmarks` — Marcadores locales (título, nota local, timestamp).
7. `protected_recordings` — Registro auditable de grabaciones protegidas contra retención.
8. `storage_locations` — Ubicaciones de almacenamiento autorizadas.
9. `storage_usage` — Resumen de consumo por cámara.
10. `export_jobs` — Historial de exportaciones locales.
11. `recovery_jobs` — Auditoría de recuperaciones ejecutadas.
12. `recording_health_events` — Eventos de salud del motor NVR (errores de escritura, retención, límites).

## 3. Seguridad y consistencia (`RecordingIndexRepository`)

- **Prevención de inyección SQL:** todas las consultas usan exclusivamente parámetros vinculados (`?`) vía `SQLiteDatabase.query(...)`.
- **Consultas paginadas:** `querySegments(cameraId, fromMs, toMs, protectedOnly, limit, offset)` limita hasta 500 filas por página.
- **Reconciliación disco ↔ índice (`reconcileWithDisk()`):** deduplica rutas repetidas y marca archivos eliminados externamente como `UNAVAILABLE` sin ocultar pérdidas.
