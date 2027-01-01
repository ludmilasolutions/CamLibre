# CamLibre — Mission 00 Deep Audit Report

- **Target Repository:** `https://github.com/ludmilasolutions/CamLibre.git`
- **Reference Commit:** `34c66179fbe2e94d82219af725ee8885e4f283a5` (HEAD prior to branch: `e6958c7`)
- **Work Branch:** `antigravity/mission-00-stability-security`
- **Target Release Candidate:** `v1.0.1` (`versionCode=2`)
- **Baseline APK v1.0.0:** `66,708 bytes`, SHA-256 `547315f90cd71bbd54def49e79e02eb5c71aebfcc5cc7591cd3bc00cb9cb031d`

---

## Summary by Severity

| Severity | Found | Resolved in v1.0.1 | Open |
| --- | :---: | :---: | :---: |
| **P0 (Crítico)** | 5 | 5 | 0 |
| **P1 (Alto)** | 5 | 5 | 0 |
| **P2 (Medio)** | 4 | 4 | 0 |
| **P3 (Bajo)** | 2 | 2 | 0 |
| **Total** | **16** | **16** | **0** |

---

## Detailed Findings

### P0 — Críticos

#### [P0-1] Almacenamiento de contraseñas en texto plano y backup automático habilitado
- **Archivos / Líneas:** `CameraProfile.java:61`, `CameraStore.java:43`, `AndroidManifest.xml:12`
- **Evidencia:** `o.put("password", password)` serializaba contraseñas sin cifrar en `SharedPreferences` (`camlibre_prefs`) con `android:allowBackup="true"`.
- **Impacto:** Extracción trivial de credenciales de cámaras mediante Android Auto Backup, transferencia de dispositivo o `adb backup`.
- **Causa raíz:** Ausencia de cifrado autenticado respaldado por Keystore y exclusiones de backup.
- **Solución implementada:** Se implementó `SecureCredentialCipher.java` (Android Keystore `AES-256-GCM`, IV aleatorio de 12 bytes, tag de 128 bits), migración automática sin pérdida `v1 → v2` en `CameraStore.java`, preservación no destructiva ante errores de Keystore, `android:allowBackup="false"`, `backup_rules.xml` y `data_extraction_rules.xml`.
- **Pruebas de regresión:** `testAesGcmRoundTripAndTamperDetection`, `testLegacyPlaintextMigration`, `testKeystoreErrorPreservesStoredProfiles`.

#### [P0-2] Contraseñas de firma hardcodeadas y mezcla de firma dev/producción en `build.sh`
- **Archivos / Líneas:** `build.sh:64-78`
- **Evidencia:** Contraseña literal incrustada en `-storepass`, `-keypass`, `--ks-pass`, `--key-pass`, con regeneración automática de `camlibre-release.jks`.
- **Impacto:** Exposición de credenciales de firma en el historial público y riesgo de regeneración accidental que rompería actualizaciones futuras.
- **Causa raíz:** Script de compilación prototipo sin separación de perfiles ni gestión por variables de entorno.
- **Solución implementada:** Separación estricta `--mode debug` vs `--mode release`, eliminación total de contraseñas hardcodeadas, variables obligatorias (`CAMLIBRE_KEYSTORE`, `CAMLIBRE_KEY_ALIAS`, `CAMLIBRE_STORE_PASS`, `CAMLIBRE_KEY_PASS`), prohibición de regenerar keystores de producción, verificación automática `apksigner verify` y generación de `.sha256`.
- **Pruebas de regresión:** `scripts/run-qa.sh` (`[QA 1/5]` escaneo de secretos, `[QA 3/5]` guarda de `release` sin env vars).

#### [P0-3] Exposición de credenciales incrustadas en URLs, subtítulos y errores
- **Archivos / Líneas:** `CameraProfile.java:45-48`, `RtspClient.java:96-112`, `MjpegClient.java:53`
- **Evidencia:** `getSubtitle()` mostraba `streamUrl` en crudo (incluyendo `user:pass@`); mensajes de error incluían URLs sin sanitizar.
- **Impacto:** Fuga visual y en logs/diagnósticos de contraseñas de cámara.
- **Causa raíz:** Falta de normalización y sanitización centralizada de URLs.
- **Solución implementada:** Se creó `UrlSanitizer.java` para extraer credenciales incrustadas hacia campos cifrados, enmascarar URLs en subtítulos (`***@`) y redactar secretos/cabeceras `Authorization` en mensajes y reportes diagnósticos.
- **Pruebas de regresión:** `testUrlSanitizerAndDiagnosticRedaction`, `testLegacyPlaintextMigration`.

#### [P0-4] Truncamiento silencioso de buffers, inicialización prematura de `MediaCodec` y falsos "frames recibidos"
- **Archivos / Líneas:** `HardwareVideoDecoder.java:122,144`, `StreamActivity.java:267,309`
- **Evidencia:** `Math.min(data.length, inBuf.capacity())` truncaba keyframes grandes; `else if (cachedSps != null)` inicializaba H.264 sin PPS; `hasReceivedVideo = true` se activaba antes del renderizado real.
- **Impacto:** Corrupción visual, pantalla verde/negra, estadísticas FPS inexactas y falta de reconfiguración al cambiar codec o resolución.
- **Causa raíz:** Alimentación directa de chunks multi-NAL sin gating de parameter sets ni lectura de `INFO_OUTPUT_FORMAT_CHANGED`.
- **Solución implementada:** Gating estricto (`SPS+PPS` para H.264, `VPS+SPS+PPS` para H.265), alimentación NAL por NAL sin truncamiento, reconfiguración limpia ante cambio de codec/SPS, lectura real de resolución en `INFO_OUTPUT_FORMAT_CHANGED`, backpressure controlado con recuperación en IDR y diferenciación explícita entre bytes recibidos y frames renderizados.
- **Pruebas de regresión:** `testAnnexBSplitterAndKeyFrames` (renderizado hardware en dispositivo físico pendiente de validación en hardware real).

#### [P0-5] Pérdida de grabaciones al salir/desconectar, archivos incompletos en galería y falsos mensajes de éxito
- **Archivos / Líneas:** `StreamActivity.java:363-487`, `HardwareVideoDecoder.java:196-225`
- **Evidencia:** `stopAllStreams()` destruía `MediaMuxer` sin exportar la grabación activa; `MediaStore` escribía sin `IS_PENDING=1`; los Toasts de éxito se mostraban incluso si `uri == null`; el archivo temporal se borraba sin verificar bytes copiados.
- **Impacto:** Pérdida silenciosa de videos grabados, archivos corruptos visibles en la galería y mensajes engañosos.
- **Causa raíz:** Desacoplamiento entre ciclo de vida de `StreamActivity`, finalización de `MediaMuxer` y verificación de escritura.
- **Solución implementada:** Finalización y exportación automática al pausar/salir/desconectar, `Mp4IntegrityChecker` verificando átomos ISO-BMFF (`ftyp`, `moov`, `mdat`), chequeo de espacio libre (`StatFs >= 15 MB`), escritura segura con `IS_PENDING=1 → verify → IS_PENDING=0`, conservación del archivo temporal ante fallos y avisos explícitos de *"solo video (sin audio)"*.
- **Pruebas de regresión:** `testMp4IntegrityChecker`.

---

### P1 — Altos

#### [P1-1] Reintentos infinitos ante `401` RTSP, buffers FU-A sin límite y falta de validación de secuencia RTP
- **Archivos / Líneas:** `RtspClient.java:81-200`
- **Impacto:** Bloqueo de cuentas en cámaras por reintentos infinitos, riesgo de `OutOfMemoryError` y corrupción de NALs fragmentados ante pérdida de paquetes.
- **Solución implementada:** Parada permanente ante `401`/`403`/`404`, soporte RFC 2617 `Digest qop=auth`, límites estrictos (`8 KB` línea, `64` cabeceras, `128 KB` SDP, `4 MB` FU), validación de secuencia RTP en `RtpDepacketizer` y prevención de workers duplicados.
- **Pruebas de regresión:** `testRtspSdpAndDigestQop`, `testRtpDepacketizerH264AndH265AndPacketLoss`, `testRtpDepacketizerMemoryCap`, `testMockRtspServerHappyPathAndDisconnect`, `testMockRtspServer401StopsImmediately`.

#### [P1-2] Buffers V380 sin cota, reintentos agresivos y cierre incompleto de socket auth
- **Archivos / Líneas:** `V380Client.java:105-380`
- **Impacto:** Riesgo de OOM en paquetes malformados, reconexiones sin límite y bloqueos temporales en `stop()`.
- **Solución implementada:** Límites `4 MB` video / `256 KB` audio / cola PTZ acotada a 32, parada definitiva ante códigos `1011`/`1012`/`1018`/`0x9c`, backoff exponencial acotado (máx. 8 intentos / 15 s) y cierre determinístico de sockets auth y stream.
- **Pruebas de regresión:** `testV380AuthRoundTrip`, `testV380Packets`, `testV380CodecDetection`, `testMockV380ServerHappyPathAndCancel`, `testMockV380ServerWrongPassword1012Stops`.

#### [P1-3] OOM en MJPEG, fuga de credenciales en redirecciones HTTP cross-host y saturación del hilo UI
- **Archivos / Líneas:** `MjpegClient.java:50-115`, `StreamActivity.java:334-361`
- **Impacto:** Consumo excesivo de memoria, potencial fuga de `Authorization: Basic` hacia terceros en `302` y trabas en UI/cancelación.
- **Solución implementada:** Límite de `4 MB` por frame, pre-validación de dimensiones (`inJustDecodeBounds`, máx. `4096x4096`, `inSampleSize` automático > `1920`), bloqueo de redirecciones cross-host y downgrade HTTPS→HTTP, desconexión inmediata en `stop()` y coalescing de frames UI vía `AtomicReference<Bitmap>`.
- **Pruebas de regresión:** `testMjpegBoundsAndRedirectPolicy`, `testMjpegBoundedStreamLimit`, `testMockHttpCrossHostRedirectBlocked`.

#### [P1-4] Escaneo LAN sin máscara real, sin validación RFC 1918 y confusión entre puerto abierto y cámara verificada
- **Archivos / Líneas:** `NetworkScanner.java:195-260`, `DiscoveredCamera.java`
- **Impacto:** Falsos positivos presentados como cámaras confirmadas, rutas RTSP supuestas y riesgo de escaneo fuera de subred real o cancelación tardía.
- **Solución implementada:** Restricción estricta a interfaces privadas RFC 1918, cálculo de rango según `InterfaceAddress.getNetworkPrefixLength()` (acotado a máx. 510 hosts), distinción explícita `[VERIFICADA]` vs `[PUERTO DETECTADO]`, cancelación inmediata con `shutdownNow()` y cierre de sockets UDP.
- **Pruebas de regresión:** `testV380DiscoveryParserAndOnvif`, `testSubnetHostCalculationAndClamping`.

#### [P1-5] Fugas de ciclo de vida Android, callbacks obsoletos y conexiones en segundo plano
- **Archivos / Líneas:** `MainActivity.java:60-115`, `StreamActivity.java:200-493`
- **Impacto:** Consumo de batería/red en segundo plano, posibles crashes en Activities destruidas y sobrescritura de estado por callbacks viejos.
- **Solución implementada:** Implementación completa de `onStart`/`onStop`/`onDestroy`/`onConfigurationChanged`, cancelación de escaneo y streams en `onStop()`, `ConnectivityManager.NetworkCallback` para cambios de Wi-Fi y contador `streamGeneration` + guarda `isUiAlive()`.
- **Pruebas de regresión:** Validación estática y compilación limpia (`-Xlint:all`); verificación interactiva en emulador/dispositivo físico registrada como pendiente.

---

### P2 — Medios

- **[P2-1] Política explícita de tráfico sin cifrar (`network_security_config.xml`) y advertencias de red LAN:** Se incorporó `res/xml/network_security_config.xml`, advertencia explícita en UI para protocolos heredados sin TLS y aviso al ingresar hosts no privados.
- **[P2-2] Accesibilidad y diagnóstico local:** Touch targets elevados a `48dp`, `contentDescription` en todos los controles y diálogo de diagnóstico local sanitizado (`SessionDiagnostics.java`).
- **[P2-3] Robustez de `AdpcmAudioPlayer.java`:** Límite de paquete (`32 KB`) y reseteo de predictor/índice al silenciar o reconectar.
- **[P2-4] Exportación consistente de `ceshi.ini` en Android 8–15:** Uso de `IS_PENDING=1` en Android 10+ y validación de escritura en Android 8–9.

### P3 — Bajos

- **[P3-1] Exactitud de documentación:** Actualización de `README.md` y creación de `COMPATIBILITY-MATRIX.md` diferenciando capacidades verificadas de pendientes.
- **[P3-2] Versionado reproducible:** Incremento a `versionCode=2` / `versionName=1.0.1` y checksums SHA-256 generados automáticamente.
