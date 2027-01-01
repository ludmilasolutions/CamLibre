# Manual de Solución de Problemas — CamLibre v2.0.0 RC

---

## 1. La cámara no aparece en el descubrimiento Wi-Fi

- Verificá que tu teléfono y la cámara estén conectados a la **misma red Wi-Fi** (evitá redes de invitados con aislamiento de clientes AP Isolation).
- Algunas cámaras desactivan WS-Discovery (ONVIF) por defecto: habilitá ONVIF/RTSP en la configuración oficial del fabricante o agregá la cámara manualmente por su **dirección IP local** o **URL RTSP**.
- Recordá que un puerto abierto (ej. 554 o 80) por sí solo no garantiza que el dispositivo sea una cámara compatible.

---

## 2. Error de credenciales / Autenticación rechazada (`401 Unauthorized`)

- Verificá usuario y contraseña exactos (distingue mayúsculas/minúsculas).
- En cámaras TP-Link Tapo, EZVIZ, Hikvision o Dahua, la contraseña de RTSP/ONVIF suele configurarse aparte de la cuenta de la app del fabricante.
- Por seguridad, CamLibre **detiene los reintentos automáticos** ante un rechazo explícito de credenciales para evitar bloquear la cámara.

---

## 3. Video en negro, "Limitada por recursos" o decodificación lenta

- En la vista **Monitoreo** multicámara, cada teléfono tiene un límite real de decodificadores hardware (`MediaCodec`). Si aparece **Limitada por recursos**, reducí el número de cámaras simultáneas o elegí el perfil **Equilibrado** o **Ahorro máximo** en *Ajustes*.
- Configurá un **stream secundario (SD)** en el perfil de la cámara para mejorar la fluidez en cuadrículas de 4 a 16 cámaras.
- Si una cámara utiliza H.265 (HEVC) en un teléfono antiguo sin decodificador hardware HEVC, cambiá el perfil de la cámara a H.264.

---

## 4. Grabación detenida o sin audio

- **Sin audio**: por privacidad, la grabación de audio está desactivada por defecto. Además, si la cámara transmite audio en un códec incompatible con el contenedor MP4 nativo del teléfono, CamLibre graba solo video y lo informa claramente en el archivo y en diagnósticos.
- **Almacenamiento lleno**: si alcanzaste el presupuesto configurado y no autorizaste la retención FIFO automática, CamLibre detiene nuevas grabaciones de forma segura sin borrar archivos.
- **Restricciones de segundo plano (Android 12–15)**: Android puede restringir alarmas exactas o servicios en segundo plano bajo modo Doze u optimización agresiva del fabricante. Mantené el permiso de notificaciones activo para el indicador persistente de grabación.

---

## 5. Error de certificado TLS en acceso remoto

- CamLibre **nunca** acepta certificados inválidos o autofirmados de forma silenciosa en conexiones `rtsps://` o `https://`.
- Para acceso remoto seguro con costo USD 0, la opción recomendada es conectar a tu red doméstica mediante una **VPN privada** (por ejemplo WireGuard o Tailscale).

---

## 6. Diagnóstico y reporte de errores

En **Ajustes → Diagnóstico** podés generar y exportar un informe local **sanitizado**. El informe incluye versión de app, protocolo, códec, resolución, FPS, bitrate, estado de NVR y eventos recientes, y **excluye automáticamente contraseñas, tokens y credenciales**.
