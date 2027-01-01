# CamLibre — Multi-Camera UX & Command Center Design (v1.3.0)

## 1. Integración con el CamLibre Design System 1.0

La experiencia multicámara conserva íntegramente la identidad visual de Mission 02 (paletas oscura `#0B0F14` y clara `#F6F8FB` con contraste WCAG 2.2 AA verificado, iconografía vectorial propia, touch targets ≥ 48dp, TalkBack, reducción de movimiento, edge-to-edge Android 15, Español de Argentina e Inglés).

## 2. Navegación principal (4 secciones)

`CamLibreComponents.BottomNavBar` evoluciona de 3 a **4 secciones**:
1. **Cámaras** (`nav_cameras`) — Inventario, búsqueda, favoritos, ubicaciones y acceso individual.
2. **Monitoreo** (`nav_monitoring`, icono vectorial `ic_cl_monitor.xml`) — Centro de comando multicámara en vivo.
3. **Grabaciones** (`nav_recordings`) — Videos MP4 y capturas JPEG locales vía MediaStore.
4. **Ajustes** (`nav_settings`) — Apariencia, Reproducción, Almacenamiento, Privacidad, **Rendimiento y Recursos Inteligentes**, Diagnóstico/Validación Hardware y Acerca de.

Al abandonar la pestaña **Monitoreo**, `MainActivity` invoca inmediatamente `monitoringController.pauseMonitoring()` para no mantener decodificadores ni sockets activos en segundo plano.

## 3. Anatomía de la pantalla Command Center (`MonitoringSectionController`)

1. **Barra de estado de recursos (Resource Pill):** Muestra el perfil activo (`Automático`, `Ahorro máximo`, `Equilibrado`, `Alto rendimiento`, `Personalizado`) y streams reales (`activos/presupuesto`). Al tocarla abre el panel bajo demanda del Smart Resource Manager (RAM, CPU, decodificadores HW, clasificación orientativa y motivo de limitación si aplica) sin recargar la cuadrícula con jerga técnica.
2. **Banner de protección térmica/recursos:** Visible únicamente cuando `ThermalProtectionManager` supera el nivel `NORMAL`.
3. **Selector de grupos/escenas:** Chips horizontales con *"Todas las cámaras"*, grupos creados por el usuario (ordenados con favoritos primero, **sin crear grupos ficticios en instalaciones nuevas**) y botón `+ Nuevo grupo`.
4. **Selector de distribución:** `1`, `2`, `4`, `6`, `9`, `16` posiciones responsivas (adapta columnas automáticamente en orientación vertical/horizontal).
5. **Cuadrícula de tarjetas multicámara (relación de aspecto 16:9 preservada):**
   - Superficie de video real (`SurfaceView` para H.264/H.265 o `ImageView` FIT_CENTER para MJPEG) o última vista previa almacenada (`PreviewCacheManager`) claramente etiquetada como **Vista previa** (nunca `LIVE`).
   - Encabezado compacto: nombre de la cámara, badge de estado honesto (`LIVE` solo con frame real, `Conectando`, `Buffering`, `Reconectando`, `Desconectada`, `Pausada`, `Vista previa`, `Limitada por recursos`, `Error de auth`, `Incompatible`) e indicador de audio selectivo.
   - Acciones contextuales (tocar tile → **Focus Mode** en `StreamActivity`; botón menú `⋮` → Enfocar pantalla completa, Escuchar esta cámara, Grabar/Detener grabación, Reordenar en el grupo, Quitar del grupo).
6. **Barra de audio selectivo:** Todas las cámaras inician silenciadas. Permite activar el audio de **una única cámara** a la vez y mostrar cuál está sonando.

## 4. Focus Mode (`StreamActivity`)

- Al abrir una cámara desde el Command Center, `MonitoringSectionController` pausa la cuadrícula antes de iniciar `StreamActivity`, evitando conexiones duplicadas.
- Si el grupo tiene más de una cámara, la barra superior del reproductor muestra botones accesibles de 48dp `◀` y `▶` (`focus_prev_camera` / `focus_next_camera`) que cierran determinísticamente la sesión actual antes de conectar con la cámara anterior/siguiente.
- Al volver atrás, el usuario regresa a la misma cuadrícula y grupo sin pérdida de configuración.
