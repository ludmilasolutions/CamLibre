# CamLibre — Recording Recovery Manager (Fase I)

## 1. Clasificación honesta de archivos interrumpidos

`RecordingRecoveryManager.inspectFile(File)` inspecciona archivos en el directorio temporal de CamLibre sin modificarlos ni borrarlos, clasificándolos en 5 categorías:

| Clasificación | Significado real | Acción automática |
|---|---|---|
| `VALID` | Contenedor MP4 íntegro (`ftyp + moov + mdat`) | Listo para uso |
| `RECOVERABLE` | Archivo `.tmp`/`.part`/`.publishing` que ya contiene un MP4 íntegro pendiente de publicación | Se copia al destino, se re-valida la copia, se indexa en SQLite y recién después se limpia el temporal |
| `PARTIALLY_RECOVERABLE` | Contiene `ftyp + mdat`, pero **falta el átomo `moov`** por cierre abrupto antes de `MediaMuxer.stop()` | Se preserva intacto; **no** se promete reparación mágica universal ni se borra automáticamente |
| `CORRUPT` | Vacío (<32 bytes) o estructura ISO-BMFF rota | Se preserva hasta autorización explícita del usuario |
| `UNAVAILABLE` | Archivo faltante en disco | Marcado `UNAVAILABLE` en SQLite durante reconciliación |

## 2. Garantías de seguridad

- **Trabajo sobre copia (`recoverValidFileSafely`):** copia primero el temporal al destino, valida con `Mp4IntegrityChecker` y commitea en SQLite antes de tocar el archivo original.
- **Sin eliminación sin autorización:** `deleteUnrecoverableAuthorized(tempDir, targetFile, userAuthorized)` rechaza cualquier borrado si `userAuthorized == false`, si la ruta escapa de `tempDir` o si el archivo resulta ser `VALID`/`RECOVERABLE`.
- **Sin FFmpeg pesado:** mantiene 0 dependencias externas y evita inflar el APK.
