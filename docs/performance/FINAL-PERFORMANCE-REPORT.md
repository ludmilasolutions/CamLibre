# CamLibre — Final Performance & Footprint Report (`v2.0.0 RC`)

## 1. Evolución del tamaño del APK (0 dependencias externas)

| Versión | Misión | Tamaño APK Debug | Variación acumulada | Dependencias externas |
|---|---|---:|---:|---:|
| v1.0.0 | Base inicial | 66.708 bytes | — | 0 |
| v1.0.1 | Mission 00 (Security & Stability) | 91.490 bytes | +24.782 B | 0 |
| v1.1.0 | Mission 01 (Universal Engine) | 136.546 bytes | +69.838 B | 0 |
| v1.2.0 | Mission 02 (Design System & UI/UX) | 240.804 bytes | +174.096 B | 0 |
| v1.3.0 | Mission 03 (Multi-Camera & Resource Manager) | 281.840 bytes | +215.132 B | 0 |
| v1.4.0 | Mission 04 (Local NVR Engine) | 347.376 bytes | +280.668 B | 0 |
| v1.6.0 | Mission 06 (Remote Access & Backup) | 363.760 bytes | +297.052 B | 0 |
| **v2.0.0 RC** | **Mission 07 (Certification)** | **363.760 bytes** (~355,2 KiB) | **+297.052 B** | **0** |

---

## 2. Benchmarks JVM / Loopback medidos (NO sustituyen perfilado en teléfono físico)

Mediciones reales registradas por `./scripts/run-qa.sh` en el entorno Linux x86_64 (OpenJDK 21):

- **Planificación de cuadrícula multicámara (1000 iteraciones):** `1.8 µs – 8.3 µs` para layouts de 1 a 16 posiciones (`Mission03MultiCamTests`).
- **Ciclo open/switch/close de 4 streams simulados (10x):** `~358 ms`, **0 fugas de hilos** (`JVM threads before=1, after=1`).
- **Escritura NVR concurrente sintética (1 / 2 / 4 cámaras):** `10.7 ms / 15.5 ms / 32.5 ms`; consulta de índice `5.3 µs`; cálculo de timeline `16.5 µs`; **0 fugas de hilos** (`Mission04NvrTests`).
- **Flujo End-to-End Headless (`MockRtspServer → NVR → MP4 → Index → Timeline → Playback`):** `~382 ms` (`Mission041IntegrationTests`).
- **Análisis de movimiento local (`MotionDetector` + buffer pre-evento acotado):** `< 10 ms` por prueba de escena estática/ruido nocturno y `~78 ms` con grabación real por evento (`Mission05LocalAiTests`).

---

## 3. Controles de protección de recursos implementados

- **Smart Resource Manager:** presupuestos explícitos de decodificadores `MediaCodec`, memoria, sockets, hilos, ancho de banda, grabaciones activas y carga térmica.
- **Perfiles operativos:** `AUTO`, `MAX_SAVER`, `BALANCED`, `HIGH_PERF`, `CUSTOM` (con límites de seguridad no anulables).
- **Concurrencia NVR:** bloqueo por sesión (`writeLock`), colas acotadas y finalización asíncrona fuera del hilo principal (`Main Thread`).
- **Inteligencia adaptativa:** reducción automática de FPS de análisis y desactivación segura ante presión térmica o batería baja.
- **Pendiente (`HARDWARE_REQUIRED`):** perfilado real de PSS (`dumpsys meminfo`), batería, temperatura y estabilidad de varias horas en dispositivo Android físico.
