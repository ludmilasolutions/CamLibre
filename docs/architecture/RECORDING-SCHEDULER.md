# CamLibre — Local Recording Scheduler & Foreground Service (Fases E3 & S)

## 1. `RecordingScheduler`

Soporta programaciones por cámara con:
- Bitmask semanal (`DAY_SUN`..`DAY_SAT`), hora inicio y fin (`0..1439`).
- **Ventanas que cruzan la medianoche** (ej. `22:00 → 06:00`): evalúa correctamente el día actual para el tramo nocturno y el bit del día anterior para el tramo de madrugada (`00:00..05:59`), respetando la zona horaria vigente (`TimeZone`).
- **Detección de conflictos (`schedulesOverlap` / `findConflictingScheduleIds`):** detecta superposiciones sobre una semana canónica incluyendo cruces de medianoche.
- **Precondiciones reales:** solo cargando (`chargingOnly`), porcentaje mínimo de batería (`minBatteryPct`), Wi-Fi local (`wifiOnly`), estado de restricción en segundo plano.
- **Estados claros:** `ACTIVE`, `UPCOMING`, `OMITTED_BATTERY`, `OMITTED_CHARGING`, `OMITTED_WIFI`, `BLOCKED_BACKGROUND`, `PAUSED`.

## 2. `ForegroundRecordingService` (Android 8.0–15)

- Declarado con `android:exported="false"` y `android:foregroundServiceType="dataSync"` (permisos `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`).
- Notificación persistente visible mostrando la cantidad de cámaras grabando y botón directo **Detener todo** (`ACTION_STOP_ALL`).
- Retorna `START_NOT_STICKY`: Android **jamás** reinicia grabaciones silenciosamente tras una detención explícita o cierre del proceso.
- **Limitaciones de Android documentadas:** en Android 12–15 (API 31–35), el sistema puede bloquear o retrasar el inicio de un Foreground Service desde segundo plano (`ForegroundServiceStartNotAllowedException`) o bajo modo Doze. CamLibre **no** solicita `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` ni `SCHEDULE_EXACT_ALARM` por defecto, no intenta evadir Doze e informa honestamente toda programación omitida o bloqueada.
