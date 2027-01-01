# Manual de Usuario — CamLibre v2.0.0 RC

CamLibre es una aplicación nativa de Android para monitorear y grabar cámaras IP y Wi-Fi de forma **100 % local, privada y sin publicidad ni suscripciones**.

---

## 1. Requisitos

- Dispositivo Android 8.0 (API 26) a Android 15 (API 35).
- Red Wi-Fi local (o VPN privada configurada por el usuario) compartida con tus cámaras IP/Wi-Fi.
- Credenciales autorizadas de tus propias cámaras.

---

## 2. Primeros pasos — Agregar una cámara

1. Abrí CamLibre y tocá **Agregar cámara** (`+`).
2. Elegí uno de los métodos disponibles:
   - **Buscar cámaras en mi Wi-Fi**: descubrimiento local mediante WS-Discovery (ONVIF) y puertos estándar dentro de tu subred LAN autorizada.
   - **Agregar por dirección IP / ONVIF / RTSP / V380 / HTTP-MJPEG**: ingreso manual.
3. Ingresá el usuario y la contraseña de tu cámara. Las credenciales se cifran localmente con **AES-256-GCM** respaldado por Android Keystore.
4. Tocá **Probar conexión** para verificar comunicación, autenticación y capacidades reales (video, audio, PTZ, iluminación, stream secundario).
5. Asigná un nombre, ubicación (*Casa, Comercio, Oficina, Depósito, Exterior*), calidad predeterminada y guardá el perfil.

---

## 3. Navegación principal

- **Cámaras**: listado de tus cámaras, favoritos, búsqueda, vista compacta o de tarjetas, estado real de conexión y acceso rápido al reproductor.
- **Monitoreo**: centro multicámara con cuadrículas de **1, 2, 4, 6, 9 y 16** posiciones. La cantidad de streams simultáneos activos se ajusta automáticamente según el perfil operativo y los recursos reales del dispositivo (*Smart Resource Manager*).
- **Grabaciones**: línea de tiempo local con zoom por día/hora/minuto, filtro por cámara, reproducción continua entre segmentos, protección de clips importantes y exportación a la galería (MediaStore).
- **Ajustes**: tema claro/oscuro, perfil de recursos (*Automático, Ahorro máximo, Equilibrado, Alto rendimiento, Personalizado*), almacenamiento NVR, retención, privacidad, bloqueo de app, acceso remoto, respaldo cifrado de configuración y diagnósticos sanitizados.

---

## 4. Reproductor en vivo y control PTZ

- **Gestos**: toque simple para mostrar/ocultar controles, pellizco o doble toque para zoom digital (independiente del zoom óptico PTZ).
- **Controles visibles según capacidades reales**: CamLibre nunca muestra controles que la cámara no soporte (si la cámara no declara PTZ o iluminación, esos controles permanecen ocultos).
- **PTZ seguro**: al soltar el control direccional, cambiar de pantalla o cerrar la sesión, CamLibre envía `Stop` automáticamente.

---

## 5. Grabación local (NVR), programaciones y eventos

- **Grabación manual**: botón **REC** en el reproductor con cronómetro real y confirmación al finalizar.
- **Grabación continua y programada**: desactivadas por defecto; se habilitan explícitamente por cámara respetando el presupuesto de almacenamiento configurado y el servicio en primer plano (`ForegroundRecordingService`) con notificación persistente y botón **Detener todo**.
- **Detección de movimiento local**: procesamiento 100 % en el dispositivo con zonas de interés, zonas ignoradas y supresión de cambios de iluminación y ruido nocturno. No utiliza nube ni reconocimiento facial/biométrico.
- **Política de retención**: la eliminación automática FIFO requiere consentimiento explícito y nunca borra clips marcados como **Protegidos** ni archivos ajenos a CamLibre.

---

## 6. Acceso remoto seguro y respaldo de configuración

- **Prioridad de conexión**: 1) LAN directa → 2) VPN privada del usuario (WireGuard/Tailscale) → 3) Endpoint remoto TLS autorizado (`rtsps://` / `https://`).
- CamLibre **nunca** abre puertos del router (sin UPnP) ni utiliza servidores de retransmisión externos.
- **Respaldo cifrado de configuración**: permite exportar e importar perfiles de cámaras en un archivo cifrado con **PBKDF2WithHmacSHA256 (100.000 iteraciones) + AES-256-GCM**. Nunca incluye grabaciones privadas ni contraseñas en texto plano.
