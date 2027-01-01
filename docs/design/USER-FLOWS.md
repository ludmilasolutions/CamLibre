# CamLibre — User Flows (v1.2.0)

## 1. Flujo de alta guiada de cámara (Smart Onboarding 2.0)
```
[Mis Cámaras (+)]
   └─► Paso 1: Elegir método (prioridad: "Buscar cámaras en mi Wi-Fi")
         ├─► Paso 2: Descubrimiento LAN autorizado (progreso real + nivel de confianza + cancelar)
         │     └─► Elegir dispositivo (o fallback manual)
         └─► Paso 3: Conexión y credenciales (mostrar/ocultar contraseña + explicación AES-256)
               ├─► [Probar conexión] ─► Paso 4: Etapas reales (Conectando → Autenticando → Capacidades → Stream → Vista previa)
               │     ├─► Éxito ─► Paso 5: Personalizar (Nombre, Ubicación, Favorito, HD/SD)
               │     │              └─► Paso 6: Guardado cifrado ─► [Abrir cámara]
               │     └─► Error (3 partes: qué pasó + guía + volver; sin auto-reintento en AUTH_FAILED)
               └─► [Guardar sin probar (avanzado)] ─► Paso 5 (marcado "Sin verificar") ─► Paso 6
```

## 2. Flujo de monitoreo en vivo y PTZ seguro
```
[Tarjeta en Mis Cámaras] ─► StreamActivity
   ├─► Conexión vía CameraConnectionManager (sin sesiones duplicadas)
   ├─► Primer frame real ─► Oculta carga, activa insignia LIVE, guarda miniatura en PreviewCacheManager (si habilitado)
   ├─► Gestos en video: Toque simple (HUD), Doble toque (2x/1x digital), Pinch (1x–4x), Pan (si >1x)
   ├─► Controles visibles SOLO si CameraCapabilities lo respalda
   ├─► PTZ: Mantener flecha → comando continuo; Soltar / Cancelar / Salir / 12s → PTZ:Stop garantizado
   └─► Al salir (onStop): detiene PTZ, exporta grabación MP4 activa a MediaStore y libera MediaCodec/sockets
```

## 3. Flujo de gestión local de grabaciones y privacidad
```
[Tab Grabaciones] ─► Consulta MediaStore/CamLibre ─► Filtrar (Todo/Videos/Fotos) ─► Abrir / Compartir / Detalles / Eliminar (guardia isOwnedByCamLibre + confirmación)
[Tab Ajustes] ─► Tema (Oscuro/Claro/Sistema) | Desactivar vistas previas (borra caché) | Activar App Lock (BiometricPrompt + FLAG_SECURE) | Limpiar caché temporal (nunca toca grabaciones)
```
