package com.camlibre.app.compatibility;

import com.camlibre.app.engine.CameraProtocol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Extensible registry of 21 IP/Wi-Fi camera families with transparent verification
 * statuses, cloud dependencies, setup requirements, and technical references.
 *
 * Never claims physical verification where none occurred, and never assumes all
 * models from a single manufacturer expose the same protocols.
 */
public class CameraCompatibilityRegistry {

    private final List<DeviceCompatibilityEntry> entries = new ArrayList<>();

    public CameraCompatibilityRegistry() {
        registerDefaults();
    }

    public List<DeviceCompatibilityEntry> getAll() {
        return Collections.unmodifiableList(entries);
    }

    public DeviceCompatibilityEntry findByVendorHint(String hint) {
        if (hint == null || hint.trim().isEmpty()) return null;
        String lower = hint.trim().toLowerCase(Locale.US);
        for (DeviceCompatibilityEntry e : entries) {
            if (e.id.equalsIgnoreCase(lower)
                    || e.vendorOrPlatform.toLowerCase(Locale.US).contains(lower)
                    || e.knownModels.toLowerCase(Locale.US).contains(lower)) {
                return e;
            }
        }
        return null;
    }

    public final void register(DeviceCompatibilityEntry entry) {
        if (entry != null) entries.add(entry);
    }

    private void registerDefaults() {
        register(new DeviceCompatibilityEntry(
                "onvif-generic", "Cámaras ONVIF Genéricas (Profile S / T)",
                "Cámaras IP compatibles con ONVIF Device/Media/PTZ",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP, CameraProtocol.RTSPS),
                "Video H.264/H.265, Audio G.711, PTZ, Presets, Snapshots, Grabación MP4",
                "Habilitar ONVIF/RTSP en la cámara y crear usuario local autorizado.",
                "Ninguna (100% LAN local)",
                "No todos los modelos implementan PTZ o WS-Security de forma idéntica; requiere validación por modelo.",
                "ONVIF Core / Media / PTZ WSDL Specifications",
                "Implementado (OnvifClient + OnvifAdapter + RtspAdapter)",
                "Verificado mediante Device Lab ONVIF + RTSP simulado",
                false, CompatibilityStatus.VERIFIED_SIMULATION));

        register(new DeviceCompatibilityEntry(
                "v380", "V380 / V380 Pro (Macrovideo)",
                "KEUB GXF-59 y cámaras OEM V380 / V380 Pro",
                Arrays.asList(CameraProtocol.V380, CameraProtocol.RTSP),
                "Video H.264/H.265, Audio IMA-ADPCM, PTZ, Luz, HD/SD (en firmwares LAN no cifrados)",
                "Fijar contraseña de dispositivo en la app V380 Pro; opcionalmente ceshi.ini si el firmware soporta RTSP.",
                "Parcial (pairing inicial en app oficial; operación local en firmwares LAN compatibles)",
                "Firmwares modernos cifran el puerto 8800 (código 0x9c/-11); CamLibre no elude cifrado propietario.",
                "Documentación comunitaria Macrovideo LAN TCP 8800 / UDP 10008",
                "Implementado (V380Client + V380Adapter)",
                "Verificado en simulación loopback; pendiente prueba física en KEUB GXF-59",
                false, CompatibilityStatus.VERIFIED_SIMULATION));

        register(new DeviceCompatibilityEntry(
                "tapo", "TP-Link Tapo",
                "C100, C110, C200, C210, C220, C310, C320WS (no modelos solo batería sin hub)",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP),
                "Video H.264, Audio G.711, PTZ ONVIF (modelos Pan/Tilt), Streams HD/SD",
                "Crear 'Cuenta de cámara' local en app Tapo → Ajustes avanzados → Cuenta de cámara.",
                "Solo para alta inicial; streaming local sin nube tras configurar cuenta local",
                "Modelos a batería (ej. C420) suelen no exponer RTSP continuo por ahorro de energía.",
                "TP-Link FAQ oficial: Viewing Tapo cameras via RTSP/ONVIF",
                "Compatible vía OnvifAdapter y RtspAdapter",
                "Sin prueba en hardware físico todavía",
                false, CompatibilityStatus.DOCUMENTED_COMPATIBILITY));

        register(new DeviceCompatibilityEntry(
                "hikvision", "Hikvision",
                "Series DS-2CD, ColorVu, AcuSense (varía por firmware)",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP, CameraProtocol.RTSPS),
                "Video H.264/H.265, Audio G.711, PTZ ONVIF, Snapshots, Sub-stream",
                "Activar ONVIF y crear usuario ONVIF explícito en Configuración → Red → Integración.",
                "Ninguna para uso LAN",
                "El usuario ONVIF suele estar deshabilitado por defecto en firmwares recientes.",
                "Documentación oficial Hikvision ONVIF & RTSP",
                "Compatible vía OnvifAdapter y RtspAdapter",
                "Sin prueba en hardware físico todavía",
                false, CompatibilityStatus.DOCUMENTED_COMPATIBILITY));

        register(new DeviceCompatibilityEntry(
                "hilook", "HiLook (Hikvision)",
                "IPC-B120H, IPC-T220H, IPC-P220 (varía por modelo)",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP),
                "Video H.264/H.265, Audio G.711, PTZ ONVIF según modelo",
                "Activar ONVIF en la interfaz web local de la cámara.",
                "Ninguna para uso LAN",
                "Modelos Wi-Fi económicos pueden omitir PTZ ONVIF.",
                "Manuales técnicos HiLook / Hikvision",
                "Compatible vía OnvifAdapter y RtspAdapter",
                "Sin prueba en hardware físico todavía",
                false, CompatibilityStatus.DOCUMENTED_COMPATIBILITY));

        register(new DeviceCompatibilityEntry(
                "dahua", "Dahua",
                "Series IPC-HDW, IPC-HFW, WizSense",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP, CameraProtocol.RTSPS),
                "Video H.264/H.265, Audio G.711, PTZ ONVIF, Presets, Sub-stream",
                "Habilitar ONVIF y Digest Auth en panel web de la cámara.",
                "Ninguna para uso LAN",
                "Puede requerir sincronización horaria NTP/GetSystemDateAndTime para WS-Security.",
                "Documentación Dahua ONVIF / RTSP",
                "Compatible vía OnvifAdapter y RtspAdapter",
                "Sin prueba en hardware físico todavía",
                false, CompatibilityStatus.DOCUMENTED_COMPATIBILITY));

        register(new DeviceCompatibilityEntry(
                "imou", "Imou (Dahua Consumer)",
                "Ranger 2, Bullet 2, Cruiser (varía por versión de firmware)",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP),
                "Video H.264/H.265, PTZ ONVIF en modelos con cable/corriente",
                "Usar 'Safety Code' de la etiqueta como contraseña local (usuario admin).",
                "Alta inicial vía app Imou; LAN RTSP/ONVIF en modelos con corriente",
                "Modelos a batería (Cell) no exponen RTSP/ONVIF persistente.",
                "Base de conocimiento Imou RTSP / ONVIF",
                "Compatible vía OnvifAdapter y RtspAdapter",
                "Sin prueba en hardware físico todavía",
                false, CompatibilityStatus.DOCUMENTED_COMPATIBILITY));

        register(new DeviceCompatibilityEntry(
                "reolink", "Reolink",
                "RLC-410/510/810, E1 Pro, E1 Zoom (excluyendo modelos solo batería)",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP, CameraProtocol.RTSPS),
                "Video H.264/H.265, Audio, PTZ ONVIF (modelos PTZ), Sub-stream",
                "Activar RTSP y ONVIF en Ajustes de red → Avanzado → Ajustes de puertos.",
                "Ninguna tras activar puertos locales",
                "Modelos Argus/Lumus a batería no soportan RTSP/ONVIF directo; E1 base sin 'Pro' puede carecer de ONVIF.",
                "Reolink Support oficial: Enable RTSP/ONVIF",
                "Compatible vía OnvifAdapter y RtspAdapter",
                "Sin prueba en hardware físico todavía",
                false, CompatibilityStatus.DOCUMENTED_COMPATIBILITY));

        register(new DeviceCompatibilityEntry(
                "foscam", "Foscam",
                "Series R2, C1, FI98xx, G4 (varía por generación)",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP, CameraProtocol.MJPEG),
                "Video H.264, PTZ ONVIF, Snapshots HTTP",
                "Habilitar puerto ONVIF (888 por defecto en varios modelos) y RTSP en panel web.",
                "Ninguna en LAN",
                "Puerto ONVIF suele ser 888 en vez de 80; requiere especificarlo en endpoint.",
                "Documentación técnica Foscam CGI / ONVIF",
                "Compatible vía OnvifAdapter, RtspAdapter y MjpegAdapter",
                "Sin prueba en hardware físico todavía",
                false, CompatibilityStatus.DOCUMENTED_COMPATIBILITY));

        register(new DeviceCompatibilityEntry(
                "amcrest", "Amcrest",
                "IP2M-841, IP4M-1041, Ash21 (varía por modelo)",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP, CameraProtocol.MJPEG),
                "Video H.264/H.265, Audio G.711, PTZ ONVIF, Presets, Sub-stream",
                "Configurar contraseña local; ONVIF/RTSP activos por defecto en modelos IP.",
                "Ninguna en LAN (excepto línea SmartHome puramente cloud)",
                "Algunos modelos SmartHome desactivan ONVIF; verificar en manual del modelo.",
                "Amcrest Knowledge Base: RTSP & ONVIF",
                "Compatible vía OnvifAdapter, RtspAdapter y MjpegAdapter",
                "Sin prueba en hardware físico todavía",
                false, CompatibilityStatus.DOCUMENTED_COMPATIBILITY));

        register(new DeviceCompatibilityEntry(
                "axis", "Axis Communications",
                "Series M, P, Q, Companion (VAPIX / ONVIF)",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP, CameraProtocol.RTSPS, CameraProtocol.MJPEG),
                "Video H.264/H.265/MJPEG, Audio G.711, PTZ ONVIF, HTTPS/RTSPS",
                "Crear usuario ONVIF en System → Users / ONVIF.",
                "Ninguna (100% local)",
                "VAPIX propietario no implementado; integración mediante ONVIF/RTSP/MJPEG estándar.",
                "Axis VAPIX & ONVIF official documentation",
                "Compatible vía OnvifAdapter, RtspAdapter y MjpegAdapter",
                "Sin prueba en hardware físico todavía",
                false, CompatibilityStatus.DOCUMENTED_COMPATIBILITY));

        register(new DeviceCompatibilityEntry(
                "esp32-cam", "ESP32-CAM (Espressif CameraWebServer / ESPHome)",
                "AI-Thinker ESP32-CAM, ESP32-S3-EYE",
                Collections.singletonList(CameraProtocol.MJPEG),
                "Video HTTP MJPEG multipart, Snapshots JPEG",
                "Usar URL documentada del firmware (ej. http://IP:81/stream o http://IP/capture).",
                "Ninguna (100% LAN)",
                "Sin audio ni H.264 nativo; FPS limitado por hardware ESP32 (pacer activo en MjpegClient).",
                "Espressif esp32-camera CameraWebServer example",
                "Implementado (MjpegClient + MjpegAdapter)",
                "Verificado mediante servidor HTTP/MJPEG simulado; pendiente hardware físico",
                false, CompatibilityStatus.VERIFIED_SIMULATION));

        register(new DeviceCompatibilityEntry(
                "ezviz", "EZVIZ (Hikvision Consumer)",
                "C1C, C6N, H8C, C3W (varía según firmware)",
                Collections.singletonList(CameraProtocol.RTSP),
                "Video H.264/H.265 vía RTSP local cuando está habilitado",
                "Activar LAN Live View en app EZVIZ y usar código de verificación de la etiqueta como contraseña.",
                "Alta inicial y gestión en nube EZVIZ; RTSP local opcional",
                "Muchos modelos carecen de ONVIF completo o desactivan RTSP en actualizaciones.",
                "EZVIZ Support: Local LAN / RTSP access",
                "Compatible parcialmente vía RtspAdapter",
                "Sin prueba en hardware físico",
                false, CompatibilityStatus.EXPERIMENTAL));

        register(new DeviceCompatibilityEntry(
                "xiaomi", "Xiaomi / Mi Home",
                "Mi 360°, C200, C300, Outdoor CW400",
                Collections.emptyList(),
                "Protocolo propietario P2P/MiOT cifrado",
                "Sin RTSP/ONVIF oficial en firmware de fábrica.",
                "Alta dependencia de nube Mi Home",
                "No soportado nativamente en stock firmware; CamLibre no realiza hacks ni firmwares modificados.",
                "Documentación oficial Xiaomi Mi Home",
                "No implementado (sin interfaz estándar abierta)",
                "No aplica",
                false, CompatibilityStatus.UNSUPPORTED));

        register(new DeviceCompatibilityEntry(
                "tuya", "Tuya / Smart Life",
                "Cámaras OEM Tuya / Smart Life (varias marcas)",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP),
                "Solo en modelos donde el fabricante habilitó expresamente 'Ajustes ONVIF' en la app",
                "Verificar si la app Smart Life muestra menú 'ONVIF' en ajustes de la cámara.",
                "Alta (la mayoría son 100% nube P2P WebRTC/Tuya)",
                "La gran mayoría de modelos Tuya económicos NO incluyen ONVIF ni RTSP.",
                "Documentación Tuya IPC SDK (ONVIF optional feature)",
                "Solo si el dispositivo expone ONVIF/RTSP oficial",
                "Sin prueba en hardware físico",
                false, CompatibilityStatus.EXPERIMENTAL));

        register(new DeviceCompatibilityEntry(
                "yoosee", "Yoosee (Gwell)",
                "Cámaras OEM Yoosee (varía mucho por lote)",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP),
                "Video H.264/RTSP solo en modelos con opción 'RTSP' en app Yoosee",
                "Activar interruptor RTSP en la app Yoosee y fijar contraseña RTSP.",
                "Parcial / Alta según lote",
                "Muchos lotes recientes eliminaron RTSP/ONVIF local.",
                "Documentación comunitaria Yoosee RTSP",
                "Solo vía OnvifAdapter / RtspAdapter si está habilitado",
                "Sin prueba en hardware físico",
                false, CompatibilityStatus.EXPERIMENTAL));

        register(new DeviceCompatibilityEntry(
                "icsee", "iCSee / XMEye (Xiongmai)",
                "Cámaras domo/bullet Xiongmai con app iCSee",
                Arrays.asList(CameraProtocol.ONVIF, CameraProtocol.RTSP),
                "Video H.264/H.265, ONVIF en modelos con cable o corriente (puerto 8899/80)",
                "Muchos modelos soportan ONVIF en puerto 8899 o RTSP 554; modelos solo batería no.",
                "Parcial (pairing en iCSee; ONVIF local en modelos compatibles)",
                "Protocolo propietario DVRIP/Sofia (34567) no implementado en v1.1.0; requiere ONVIF/RTSP.",
                "Documentación Xiongmai ONVIF/RTSP",
                "Vía OnvifAdapter / RtspAdapter en modelos con ONVIF/RTSP",
                "Sin prueba en hardware físico",
                false, CompatibilityStatus.DOCUMENTED_COMPATIBILITY));

        register(new DeviceCompatibilityEntry(
                "ycc365", "YCC365 / YCC365 Plus",
                "Cámaras OEM YCC365 Plus",
                Collections.emptyList(),
                "Protocolo propietario P2P en nube",
                "Sin RTSP/ONVIF estándar documentado en firmware oficial.",
                "Total (nube propietaria)",
                "No soportado: depende de servidores propietarios cerrados.",
                "Análisis público ecosistema YCC365",
                "No implementado",
                "No aplica",
                false, CompatibilityStatus.UNSUPPORTED));

        register(new DeviceCompatibilityEntry(
                "ubox", "UBox",
                "Cámaras solares / 4G / batería con app UBox",
                Collections.emptyList(),
                "Protocolo propietario P2P de bajo consumo",
                "Sin servidor RTSP/ONVIF local debido a arquitectura sleep/batería.",
                "Total (nube P2P)",
                "No soportado por arquitectura cerrada orientada a nube.",
                "Documentación ecosistema UBox",
                "No implementado",
                "No aplica",
                false, CompatibilityStatus.UNSUPPORTED));

        register(new DeviceCompatibilityEntry(
                "v720", "V720",
                "Mini cámaras económicas con app V720",
                Collections.emptyList(),
                "Protocolo UDP propietario sin estándar ONVIF/RTSP",
                "No expone ONVIF ni RTSP oficial.",
                "Parcial / Propietario",
                "No soportado en v1.1.0; requiere evaluación de protocolo abierto o fabricante.",
                "Investigación pública cámaras V720",
                "No implementado",
                "No aplica",
                false, CompatibilityStatus.UNSUPPORTED));

        register(new DeviceCompatibilityEntry(
                "a9-generic", "A9 y otras mini cámaras Wi-Fi genéricas OEM",
                "A9, HDWiFiCamPro, Little Stars, 365Cam, FtyCamPro",
                Collections.singletonList(CameraProtocol.MJPEG),
                "Varía drásticamente por lote y chipset (BK7252, Anyka, Hi3518, etc.)",
                "Solo compatibles si el lote específico expone HTTP/MJPEG o RTSP/ONVIF estándar.",
                "Variable (muchos lotes son propietarios cerrados)",
                "No existe un único protocolo 'A9'; el mismo chasis se vende con distintos chips.",
                "Documentación comunitaria hardware OEM A9",
                "Solo si expone RTSP/ONVIF/MJPEG estándar",
                "Desconocido hasta probar lote físico",
                false, CompatibilityStatus.UNKNOWN));
    }
}
