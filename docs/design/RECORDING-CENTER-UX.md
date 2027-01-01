# CamLibre — Recording Center UX/UI (Fase V — v1.4.0)

## 1. Organización en 6 sub-secciones (`RecordingsSectionController`)

Preservando íntegramente el **CamLibre Design System 1.0** (modo oscuro/claro/sistema WCAG 2.2 AA, touch targets ≥ 48dp, TalkBack, Español AR + Inglés, edge-to-edge Android 15), la pestaña **Grabaciones** evoluciona a un centro NVR local dividido en 6 chips de navegación horizontal:

1. **Resumen:** sesiones NVR activas reales, segmentos indexados, protegidos, programaciones guardadas, consumo CamLibre vs espacio libre del teléfono, botón *Detener todas las grabaciones activas* (cuando aplica) y botón *Analizar y recuperar archivos interrumpidos*.
2. **Línea de tiempo:** selector de fecha (◀ / ▶), zoom temporal (`Día 24h`, `Hora 60m`, `Minutos 10m`), bloques diferenciados (manual, continua, programada, protegida, interrupción/gap, no disponible) y salto directo a `PlaybackActivity`.
3. **Archivos:** segmentos NVR indexados + videos/fotos MediaStore propios de CamLibre con filtros (`Todo`/`Videos`/`Fotos`), ordenamiento (`Más recientes`/`Más antiguos`), miniaturas reales asíncronas, reproductor integrado y BottomSheet con compartir y borrado confirmado (`isOwnedByCamLibre`).
4. **Programaciones:** alta guiada de ventanas recurrentes (aviso de conflictos superpuestos y nota transparente sobre restricciones Android de segundo plano), activación/pausa con un toque.
5. **Protegidos:** total de espacio protegido, listado de segmentos resguardados contra retención automática y marcadores locales con título y nota.
6. **Almacenamiento:** distribución real (grabaciones, protegidas, temporales), presupuesto configurable (`1/5/10/25/50 GB`), estimación de autonomía (`StorageForecastEngine`), selector de retención con confirmación explícita de opt-in y ejecución manual controlada.

## 2. Reproductor histórico (`PlaybackActivity`)

- Pantalla completa oscura con `WindowInsets` edge-to-edge y `FLAG_SECURE` respetando App Lock.
- Controles accesibles de 48dp: Play/Pause, `-10s`/`+10s`, barra SeekBar, selector de velocidad (`0.5x..4.0x` según API), silencio, segmento anterior/siguiente (`⏮`/`⏭`), proteger (`🔒`/`🔓`), marcador local (`★`), exportar sin pérdida y compartir vía `CamLibreFileProvider` (`content://`).
