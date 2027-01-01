# CamLibre — Smart Retention Policies & Protected Recordings (Fases P & Q)

## 1. Política de retención (`RetentionPolicyManager`)

### Opciones configurables
- **`NONE` (Predeterminado):** sin eliminación automática.
- **`HOURS_24`**, **`DAYS_3`**, **`DAYS_7`**, **`DAYS_15`**, **`DAYS_30`**, **`CUSTOM_DAYS`** (1–365 días), **`STORAGE_CAP_ONLY`**.

### Activación explícita obligatoria (Opt-in)
La eliminación automática permanece **desactivada por defecto** (`explicitUserOptIn = false`). Antes de activarla, la interfaz muestra una confirmación explícita explicando qué archivos pueden borrarse y cuáles permanecen intocables.

### Prioridad de eliminación e inviolabilidad
1. Temporales inválidos previamente clasificados y autorizados.
2. Caché regenerable.
3. Segmentos propios vencidos **no protegidos** (FIFO, más antiguos primero).
4. Segmentos propios más antiguos **no protegidos** si se supera el límite de almacenamiento.

**Nunca se eliminan automáticamente:**
- Grabaciones protegidas (`protectedFlag == true`).
- Grabaciones activas (`INITIALIZING`/`WAITING_FOR_KEYFRAME`/`RECORDING`/`FINALIZING`).
- Archivos en validación, recuperación o exportación activa.
- Archivos fuera del directorio acotado de CamLibre o sin prefijo `CamLibre_`.

Si no queda espacio recuperable bajo la política autorizada, CamLibre devuelve `shouldPauseNewRecordings = true` y detiene nuevas grabaciones preservando los archivos existentes. Cada eliminación automática se registra en `recording_health_events`.

## 2. Grabaciones protegidas y marcadores locales (`ProtectedRecordingManager`)

- Proteger/desproteger segmentos con registro en `protected_recordings` y contabilidad exacta de espacio protegido.
- Borrado de archivos protegidos bloqueado salvo confirmación reforzada (`reinforcedUserConfirmation == true`).
- Marcadores locales (timestamp, título y nota) almacenados únicamente en SQLite local, buscables por texto y sin envío a servidores externos.
