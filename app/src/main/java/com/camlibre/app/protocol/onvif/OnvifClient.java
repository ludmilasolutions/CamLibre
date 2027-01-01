package com.camlibre.app.protocol.onvif;

import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.engine.ProtocolAdapter;
import com.camlibre.app.engine.StreamDescriptor;
import com.camlibre.app.security.UrlSanitizer;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import javax.net.ssl.SSLException;

/**
 * ONVIF 1.0 Standards-Based SOAP Client.
 *
 * Implemented ONVIF subset (honestly documented — not an official ONVIF conformance certification):
 * - Device Management: GetSystemDateAndTime, GetDeviceInformation, GetServices, GetCapabilities
 * - Media Service: GetProfiles, GetStreamUri, GetSnapshotUri
 * - PTZ Service: GetStatus, ContinuousMove, RelativeMove, AbsoluteMove, Stop, GetPresets, GotoPreset
 *
 * Security guarantees:
 * - XXE/DTD/size/depth protected via OnvifXmlSecurity.
 * - Strict service endpoint validation: refuses to send credentials to cross-host or non-local endpoints.
 * - Validates HTTPS certificates using system trust store (never silently bypasses TLS errors).
 * - Disables automatic HTTP redirects.
 */
public class OnvifClient {

    public static final String NS_DEVICE = "http://www.onvif.org/ver10/device/wsdl";
    public static final String NS_MEDIA = "http://www.onvif.org/ver10/media/wsdl";
    public static final String NS_PTZ = "http://www.onvif.org/ver20/ptz/wsdl";
    public static final String NS_SCHEMA = "http://www.onvif.org/ver10/schema";

    public static final class DeviceInfo {
        public String manufacturer = "";
        public String model = "";
        public String firmwareVersion = "";
        public String serialNumber = "";
        public String hardwareId = "";
    }

    public static final class ServiceEndpoints {
        public String deviceUrl = "";
        public String mediaUrl = "";
        public String ptzUrl = "";
        public boolean eventsSupported = false;
        public boolean imagingSupported = false;
    }

    public static final class PtzStatus {
        public float pan;
        public float tilt;
        public float zoom;
        public String moveStatus = "";
    }

    public static final class OnvifException extends IOException {
        public final CameraError error;

        public OnvifException(CameraError error) {
            super(error.userMessage + (error.technicalDetail.isEmpty() ? "" : " (" + error.technicalDetail + ")"));
            this.error = error;
        }
    }

    private final String deviceEndpoint;
    private final String authorizedHost;
    private final String username;
    private final String password;
    private final int timeoutMs;
    private long clockOffsetMs = 0L;

    public OnvifClient(String deviceEndpoint, String username, String password, int timeoutMs) throws OnvifException {
        String clean = UrlSanitizer.extractAndStripCredentials(deviceEndpoint).cleanUrl;
        if (clean.isEmpty()) {
            throw new OnvifException(CameraError.of(CameraError.Code.ONVIF_UNAVAILABLE, "Endpoint ONVIF vacío"));
        }
        try {
            URL u = new URL(clean);
            String scheme = u.getProtocol().toLowerCase(Locale.US);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                throw new OnvifException(CameraError.of(CameraError.Code.UNAUTHORIZED_ENDPOINT, "Esquema no permitido: " + scheme));
            }
            this.authorizedHost = u.getHost();
            if (this.authorizedHost == null || this.authorizedHost.isEmpty()) {
                throw new OnvifException(CameraError.of(CameraError.Code.ONVIF_UNAVAILABLE, "Host ONVIF inválido"));
            }
            this.deviceEndpoint = clean;
        } catch (OnvifException oe) {
            throw oe;
        } catch (Exception e) {
            throw new OnvifException(CameraError.of(CameraError.Code.ONVIF_UNAVAILABLE, "URL ONVIF inválida"));
        }
        this.username = username != null ? username : "";
        this.password = password != null ? password : "";
        this.timeoutMs = Math.max(1500, Math.min(15000, timeoutMs));
    }

    public String getDeviceEndpoint() {
        return deviceEndpoint;
    }

    public long getClockOffsetMs() {
        return clockOffsetMs;
    }

    /**
     * Validates that any secondary XAddr (Media/PTZ) or StreamUri returned by the camera
     * belongs to the same authorized host so spoofed responses cannot redirect credentials.
     */
    public static boolean isAuthorizedEndpoint(String authorizedHost, String candidateUrl) {
        if (authorizedHost == null || authorizedHost.isEmpty() || candidateUrl == null || candidateUrl.trim().isEmpty()) {
            return false;
        }
        try {
            URL u = new URL(candidateUrl.trim());
            String scheme = u.getProtocol().toLowerCase(Locale.US);
            if (!"http".equals(scheme) && !"https".equals(scheme)) return false;
            return authorizedHost.equalsIgnoreCase(u.getHost());
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Step 1: Unauthenticated GetSystemDateAndTime to compute camera clock offset for WS-Security.
     */
    public long syncSystemDateAndTime() {
        try {
            String body = "<tds:GetSystemDateAndTime xmlns:tds=\"" + NS_DEVICE + "\"/>";
            Document doc = sendSoap(deviceEndpoint, NS_DEVICE + "/GetSystemDateAndTime", body, false);
            Element utc = OnvifXmlSecurity.findFirstElement(doc, "UTCDateTime");
            if (utc != null) {
                int year = parseIntSafe(OnvifXmlSecurity.findFirstText(utc, "Year"), 0);
                int month = parseIntSafe(OnvifXmlSecurity.findFirstText(utc, "Month"), 0);
                int day = parseIntSafe(OnvifXmlSecurity.findFirstText(utc, "Day"), 0);
                int hour = parseIntSafe(OnvifXmlSecurity.findFirstText(utc, "Hour"), 0);
                int minute = parseIntSafe(OnvifXmlSecurity.findFirstText(utc, "Minute"), 0);
                int second = parseIntSafe(OnvifXmlSecurity.findFirstText(utc, "Second"), 0);
                if (year >= 2000 && month >= 1 && month <= 12 && day >= 1 && day <= 31) {
                    Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
                    cal.set(year, month - 1, day, hour, minute, second);
                    cal.set(Calendar.MILLISECOND, 0);
                    clockOffsetMs = cal.getTimeInMillis() - System.currentTimeMillis();
                }
            }
        } catch (Exception ignored) {
            // Keep offset 0 if camera does not implement GetSystemDateAndTime
        }
        return clockOffsetMs;
    }

    public DeviceInfo getDeviceInformation() throws OnvifException {
        String body = "<tds:GetDeviceInformation xmlns:tds=\"" + NS_DEVICE + "\"/>";
        Document doc = sendSoap(deviceEndpoint, NS_DEVICE + "/GetDeviceInformation", body, true);
        DeviceInfo info = new DeviceInfo();
        info.manufacturer = OnvifXmlSecurity.findFirstText(doc, "Manufacturer");
        info.model = OnvifXmlSecurity.findFirstText(doc, "Model");
        info.firmwareVersion = OnvifXmlSecurity.findFirstText(doc, "FirmwareVersion");
        info.serialNumber = OnvifXmlSecurity.findFirstText(doc, "SerialNumber");
        info.hardwareId = OnvifXmlSecurity.findFirstText(doc, "HardwareId");
        return info;
    }

    public ServiceEndpoints getServicesAndCapabilities() throws OnvifException {
        ServiceEndpoints eps = new ServiceEndpoints();
        eps.deviceUrl = deviceEndpoint;

        // Try GetServices first (ONVIF 2.x standard)
        try {
            String body = "<tds:GetServices xmlns:tds=\"" + NS_DEVICE + "\"><tds:IncludeCapability>false</tds:IncludeCapability></tds:GetServices>";
            Document doc = sendSoap(deviceEndpoint, NS_DEVICE + "/GetServices", body, true);
            for (Element svc : OnvifXmlSecurity.findElementsByLocalName(doc, "Service")) {
                String ns = OnvifXmlSecurity.findFirstText(svc, "Namespace").toLowerCase(Locale.US);
                String xaddr = OnvifXmlSecurity.findFirstText(svc, "XAddr");
                if (xaddr.isEmpty()) continue;
                if (!isAuthorizedEndpoint(authorizedHost, xaddr)) {
                    throw new OnvifException(CameraError.of(CameraError.Code.UNAUTHORIZED_ENDPOINT,
                            "Servicio ONVIF apunta a un host externo no autorizado"));
                }
                if (ns.contains("/media/")) eps.mediaUrl = xaddr;
                else if (ns.contains("/ptz/")) eps.ptzUrl = xaddr;
                else if (ns.contains("/events/")) eps.eventsSupported = true;
                else if (ns.contains("/imaging/")) eps.imagingSupported = true;
            }
        } catch (OnvifException oe) {
            if (oe.error.isAuthFailure() || oe.error.code == CameraError.Code.UNAUTHORIZED_ENDPOINT
                    || oe.error.code == CameraError.Code.CERTIFICATE_ERROR) {
                throw oe;
            }
        }

        // Fallback / enrich with GetCapabilities
        if (eps.mediaUrl.isEmpty()) {
            String body = "<tds:GetCapabilities xmlns:tds=\"" + NS_DEVICE + "\"><tds:Category>All</tds:Category></tds:GetCapabilities>";
            Document doc = sendSoap(deviceEndpoint, NS_DEVICE + "/GetCapabilities", body, true);
            Element mediaEl = OnvifXmlSecurity.findFirstElement(doc, "Media");
            if (mediaEl != null) {
                String xaddr = OnvifXmlSecurity.findFirstText(mediaEl, "XAddr");
                if (!xaddr.isEmpty()) {
                    if (!isAuthorizedEndpoint(authorizedHost, xaddr)) {
                        throw new OnvifException(CameraError.of(CameraError.Code.UNAUTHORIZED_ENDPOINT,
                                "Media XAddr ONVIF apunta a un host externo no autorizado"));
                    }
                    eps.mediaUrl = xaddr;
                }
            }
            Element ptzEl = OnvifXmlSecurity.findFirstElement(doc, "PTZ");
            if (ptzEl != null) {
                String xaddr = OnvifXmlSecurity.findFirstText(ptzEl, "XAddr");
                if (!xaddr.isEmpty() && isAuthorizedEndpoint(authorizedHost, xaddr)) {
                    eps.ptzUrl = xaddr;
                }
            }
            if (OnvifXmlSecurity.findFirstElement(doc, "Events") != null) eps.eventsSupported = true;
            if (OnvifXmlSecurity.findFirstElement(doc, "Imaging") != null) eps.imagingSupported = true;
        }
        return eps;
    }

    public List<StreamDescriptor> getMediaProfilesAndUris(String mediaEndpoint) throws OnvifException {
        validateTargetEndpoint(mediaEndpoint);
        String body = "<trt:GetProfiles xmlns:trt=\"" + NS_MEDIA + "\"/>";
        Document doc = sendSoap(mediaEndpoint, NS_MEDIA + "/GetProfiles", body, true);

        List<Element> profiles = OnvifXmlSecurity.findElementsByLocalName(doc, "Profiles");
        List<StreamDescriptor> result = new ArrayList<>();
        int index = 0;
        for (Element p : profiles) {
            String token = p.getAttribute("token");
            if (token == null || token.isEmpty()) continue;
            String name = OnvifXmlSecurity.findFirstText(p, "Name");
            Element venc = OnvifXmlSecurity.findFirstElement(p, "VideoEncoderConfiguration");
            String codec = venc != null ? OnvifXmlSecurity.findFirstText(venc, "Encoding") : "";
            int width = venc != null ? parseIntSafe(OnvifXmlSecurity.findFirstText(venc, "Width"), 0) : 0;
            int height = venc != null ? parseIntSafe(OnvifXmlSecurity.findFirstText(venc, "Height"), 0) : 0;
            int fps = venc != null ? parseIntSafe(OnvifXmlSecurity.findFirstText(venc, "FrameRateLimit"), 0) : 0;
            int bitrate = venc != null ? parseIntSafe(OnvifXmlSecurity.findFirstText(venc, "BitrateLimit"), 0) : 0;
            Element aenc = OnvifXmlSecurity.findFirstElement(p, "AudioEncoderConfiguration");
            String audioCodec = aenc != null ? OnvifXmlSecurity.findFirstText(aenc, "Encoding") : "";

            String streamUri = getStreamUri(mediaEndpoint, token);
            String snapshotUri = "";
            try {
                snapshotUri = getSnapshotUri(mediaEndpoint, token);
            } catch (Exception ignored) {}

            result.add(new StreamDescriptor(
                    token,
                    name.isEmpty() ? ("Perfil " + (index + 1)) : name,
                    streamUri,
                    snapshotUri,
                    codec.isEmpty() ? "H264" : codec,
                    audioCodec,
                    width, height, fps, bitrate,
                    index == 0,
                    streamUri.startsWith("rtsps://") ? "RTSPS/TLS" : "RTSP/TCP"
            ));
            index++;
        }
        return result;
    }

    public String getStreamUri(String mediaEndpoint, String profileToken) throws OnvifException {
        validateTargetEndpoint(mediaEndpoint);
        String body = "<trt:GetStreamUri xmlns:trt=\"" + NS_MEDIA + "\" xmlns:tt=\"" + NS_SCHEMA + "\">"
                + "<trt:StreamSetup>"
                + "<tt:Stream>RTP-Unicast</tt:Stream>"
                + "<tt:Transport><tt:Protocol>RTSP</tt:Protocol></tt:Transport>"
                + "</trt:StreamSetup>"
                + "<trt:ProfileToken>" + OnvifXmlSecurity.xmlEscape(profileToken) + "</trt:ProfileToken>"
                + "</trt:GetStreamUri>";
        Document doc = sendSoap(mediaEndpoint, NS_MEDIA + "/GetStreamUri", body, true);
        String uri = OnvifXmlSecurity.findFirstText(doc, "Uri");
        if (uri.isEmpty()) {
            throw new OnvifException(CameraError.of(CameraError.Code.RTSP_DISABLED, "GetStreamUri devolvió URI vacía"));
        }
        // Validate host matches authorized camera host
        String uriHost = UrlSanitizer.extractHost(uri);
        if (!uriHost.isEmpty() && !authorizedHost.equalsIgnoreCase(uriHost)) {
            throw new OnvifException(CameraError.of(CameraError.Code.UNAUTHORIZED_ENDPOINT,
                    "StreamUri ONVIF apunta a un host diferente al dispositivo autorizado"));
        }
        return UrlSanitizer.extractAndStripCredentials(uri).cleanUrl;
    }

    public String getSnapshotUri(String mediaEndpoint, String profileToken) throws OnvifException {
        validateTargetEndpoint(mediaEndpoint);
        String body = "<trt:GetSnapshotUri xmlns:trt=\"" + NS_MEDIA + "\">"
                + "<trt:ProfileToken>" + OnvifXmlSecurity.xmlEscape(profileToken) + "</trt:ProfileToken>"
                + "</trt:GetSnapshotUri>";
        Document doc = sendSoap(mediaEndpoint, NS_MEDIA + "/GetSnapshotUri", body, true);
        String uri = OnvifXmlSecurity.findFirstText(doc, "Uri");
        if (!uri.isEmpty() && !isAuthorizedEndpoint(authorizedHost, uri)) {
            return "";
        }
        return UrlSanitizer.extractAndStripCredentials(uri).cleanUrl;
    }

    public PtzStatus ptzGetStatus(String ptzEndpoint, String profileToken) throws OnvifException {
        validateTargetEndpoint(ptzEndpoint);
        String body = "<tptz:GetStatus xmlns:tptz=\"" + NS_PTZ + "\">"
                + "<tptz:ProfileToken>" + OnvifXmlSecurity.xmlEscape(profileToken) + "</tptz:ProfileToken>"
                + "</tptz:GetStatus>";
        Document doc = sendSoap(ptzEndpoint, NS_PTZ + "/GetStatus", body, true);
        PtzStatus st = new PtzStatus();
        Element pt = OnvifXmlSecurity.findFirstElement(doc, "PanTilt");
        if (pt != null) {
            st.pan = parseFloatSafe(pt.getAttribute("x"), 0f);
            st.tilt = parseFloatSafe(pt.getAttribute("y"), 0f);
        }
        Element zm = OnvifXmlSecurity.findFirstElement(doc, "Zoom");
        if (zm != null) {
            st.zoom = parseFloatSafe(zm.getAttribute("x"), 0f);
        }
        st.moveStatus = OnvifXmlSecurity.findFirstText(doc, "MoveStatus");
        return st;
    }

    public void ptzContinuousMove(String ptzEndpoint, String profileToken, float panX, float tiltY, float zoomX) throws OnvifException {
        validateTargetEndpoint(ptzEndpoint);
        String body = String.format(Locale.US,
                "<tptz:ContinuousMove xmlns:tptz=\"%s\" xmlns:tt=\"%s\">"
                        + "<tptz:ProfileToken>%s</tptz:ProfileToken>"
                        + "<tptz:Velocity>"
                        + "<tt:PanTilt x=\"%.2f\" y=\"%.2f\"/>"
                        + "<tt:Zoom x=\"%.2f\"/>"
                        + "</tptz:Velocity>"
                        + "</tptz:ContinuousMove>",
                NS_PTZ, NS_SCHEMA, OnvifXmlSecurity.xmlEscape(profileToken), panX, tiltY, zoomX);
        sendSoap(ptzEndpoint, NS_PTZ + "/ContinuousMove", body, true);
    }

    public void ptzRelativeMove(String ptzEndpoint, String profileToken, float panX, float tiltY, float zoomX) throws OnvifException {
        validateTargetEndpoint(ptzEndpoint);
        String body = String.format(Locale.US,
                "<tptz:RelativeMove xmlns:tptz=\"%s\" xmlns:tt=\"%s\">"
                        + "<tptz:ProfileToken>%s</tptz:ProfileToken>"
                        + "<tptz:Translation>"
                        + "<tt:PanTilt x=\"%.2f\" y=\"%.2f\"/>"
                        + "<tt:Zoom x=\"%.2f\"/>"
                        + "</tptz:Translation>"
                        + "</tptz:RelativeMove>",
                NS_PTZ, NS_SCHEMA, OnvifXmlSecurity.xmlEscape(profileToken), panX, tiltY, zoomX);
        sendSoap(ptzEndpoint, NS_PTZ + "/RelativeMove", body, true);
    }

    public void ptzAbsoluteMove(String ptzEndpoint, String profileToken, float panX, float tiltY, float zoomX) throws OnvifException {
        validateTargetEndpoint(ptzEndpoint);
        String body = String.format(Locale.US,
                "<tptz:AbsoluteMove xmlns:tptz=\"%s\" xmlns:tt=\"%s\">"
                        + "<tptz:ProfileToken>%s</tptz:ProfileToken>"
                        + "<tptz:Position>"
                        + "<tt:PanTilt x=\"%.2f\" y=\"%.2f\"/>"
                        + "<tt:Zoom x=\"%.2f\"/>"
                        + "</tptz:Position>"
                        + "</tptz:AbsoluteMove>",
                NS_PTZ, NS_SCHEMA, OnvifXmlSecurity.xmlEscape(profileToken), panX, tiltY, zoomX);
        sendSoap(ptzEndpoint, NS_PTZ + "/AbsoluteMove", body, true);
    }

    public void ptzStop(String ptzEndpoint, String profileToken) throws OnvifException {
        validateTargetEndpoint(ptzEndpoint);
        String body = "<tptz:Stop xmlns:tptz=\"" + NS_PTZ + "\">"
                + "<tptz:ProfileToken>" + OnvifXmlSecurity.xmlEscape(profileToken) + "</tptz:ProfileToken>"
                + "<tptz:PanTilt>true</tptz:PanTilt>"
                + "<tptz:Zoom>true</tptz:Zoom>"
                + "</tptz:Stop>";
        sendSoap(ptzEndpoint, NS_PTZ + "/Stop", body, true);
    }

    public List<ProtocolAdapter.PtzPreset> ptzGetPresets(String ptzEndpoint, String profileToken) throws OnvifException {
        validateTargetEndpoint(ptzEndpoint);
        String body = "<tptz:GetPresets xmlns:tptz=\"" + NS_PTZ + "\">"
                + "<tptz:ProfileToken>" + OnvifXmlSecurity.xmlEscape(profileToken) + "</tptz:ProfileToken>"
                + "</tptz:GetPresets>";
        Document doc = sendSoap(ptzEndpoint, NS_PTZ + "/GetPresets", body, true);
        List<ProtocolAdapter.PtzPreset> presets = new ArrayList<>();
        for (Element el : OnvifXmlSecurity.findElementsByLocalName(doc, "Preset")) {
            String token = el.getAttribute("token");
            String name = OnvifXmlSecurity.findFirstText(el, "Name");
            if (token != null && !token.isEmpty()) {
                presets.add(new ProtocolAdapter.PtzPreset(token, name));
            }
        }
        return presets;
    }

    public void ptzGotoPreset(String ptzEndpoint, String profileToken, String presetToken) throws OnvifException {
        validateTargetEndpoint(ptzEndpoint);
        String body = "<tptz:GotoPreset xmlns:tptz=\"" + NS_PTZ + "\">"
                + "<tptz:ProfileToken>" + OnvifXmlSecurity.xmlEscape(profileToken) + "</tptz:ProfileToken>"
                + "<tptz:PresetToken>" + OnvifXmlSecurity.xmlEscape(presetToken) + "</tptz:PresetToken>"
                + "</tptz:GotoPreset>";
        sendSoap(ptzEndpoint, NS_PTZ + "/GotoPreset", body, true);
    }

    public CameraCapabilities buildCapabilities(ServiceEndpoints eps, List<StreamDescriptor> streams,
                                                List<ProtocolAdapter.PtzPreset> presets) {
        boolean hasVideo = streams != null && !streams.isEmpty();
        boolean hasAudio = false;
        boolean hasSnap = false;
        boolean secure = deviceEndpoint.startsWith("https://");
        if (streams != null) {
            for (StreamDescriptor s : streams) {
                if (s.audioCodec != null && !s.audioCodec.isEmpty()) hasAudio = true;
                if (s.snapshotUri != null && !s.snapshotUri.isEmpty()) hasSnap = true;
                if (s.streamUri.startsWith("rtsps://")) secure = true;
            }
        }
        boolean hasPtz = eps != null && eps.ptzUrl != null && !eps.ptzUrl.isEmpty();
        return CameraCapabilities.builder()
                .video(hasVideo)
                .audio(hasAudio)
                .twoWayAudio(false)
                .ptz(hasPtz)
                .zoom(hasPtz)
                .presets(hasPtz && presets != null && !presets.isEmpty())
                .snapshots(hasVideo || hasSnap)
                .recording(hasVideo)
                .lightControl(false)
                .qualitySelection(streams != null && streams.size() > 1)
                .secondaryStream(streams != null && streams.size() > 1)
                .events(eps != null && eps.eventsSupported)
                .configuration(true)
                .authentication(true)
                .secureTransport(secure)
                .build();
    }

    private void validateTargetEndpoint(String url) throws OnvifException {
        if (!isAuthorizedEndpoint(authorizedHost, url)) {
            throw new OnvifException(CameraError.of(CameraError.Code.UNAUTHORIZED_ENDPOINT,
                    "Endpoint ONVIF rechazado (host no autorizado)"));
        }
    }

    private Document sendSoap(String targetUrl, String soapAction, String bodyXml, boolean authenticated) throws OnvifException {
        validateTargetEndpoint(targetUrl);
        try {
            String wsHeader = authenticated ? OnvifAuth.buildWsSecurityHeader(username, password, clockOffsetMs) : "";
            String envelope = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<s:Envelope xmlns:s=\"http://www.w3.org/2003/05/soap-envelope\">"
                    + wsHeader
                    + "<s:Body>" + bodyXml + "</s:Body>"
                    + "</s:Envelope>";
            byte[] payload = envelope.getBytes(StandardCharsets.UTF_8);

            SoapHttpResult res = executeHttpPost(targetUrl, soapAction, payload, null);

            // Handle HTTP 401 Basic / Digest challenge once
            if (res.statusCode == 401 && authenticated && !username.isEmpty()) {
                String authHeader = null;
                if (res.wwwAuthenticate != null && res.wwwAuthenticate.toLowerCase(Locale.US).contains("digest")) {
                    URL u = new URL(targetUrl);
                    String path = u.getPath() + (u.getQuery() != null ? "?" + u.getQuery() : "");
                    authHeader = OnvifAuth.buildHttpDigestHeader(res.wwwAuthenticate, "POST", path, username, password);
                } else {
                    authHeader = OnvifAuth.buildHttpBasicHeader(username, password);
                }
                if (authHeader != null) {
                    res = executeHttpPost(targetUrl, soapAction, payload, authHeader);
                }
            }

            if (res.statusCode == 401 || res.statusCode == 403) {
                throw new OnvifException(CameraError.of(CameraError.Code.AUTH_FAILED,
                        "ONVIF HTTP " + res.statusCode + " rechazó las credenciales"));
            }
            if (res.statusCode == 404) {
                throw new OnvifException(CameraError.of(CameraError.Code.ONVIF_UNAVAILABLE,
                        "Servicio ONVIF no encontrado (HTTP 404)"));
            }
            if (res.statusCode >= 300 && res.statusCode < 400) {
                throw new OnvifException(CameraError.of(CameraError.Code.UNAUTHORIZED_ENDPOINT,
                        "Redirección SOAP bloqueada (HTTP " + res.statusCode + ")"));
            }

            Document doc = OnvifXmlSecurity.parseSafeXml(res.body);
            // Inspect SOAP Fault for NotAuthorized
            Element fault = OnvifXmlSecurity.findFirstElement(doc, "Fault");
            if (fault != null) {
                String faultText = fault.getTextContent() != null ? fault.getTextContent() : "";
                String lower = faultText.toLowerCase(Locale.US);
                if (lower.contains("notauthorized") || lower.contains("unauthorized") || lower.contains("failedauthentication")) {
                    throw new OnvifException(CameraError.of(CameraError.Code.AUTH_FAILED, "SOAP Fault NotAuthorized"));
                }
                throw new OnvifException(CameraError.of(CameraError.Code.ONVIF_UNAVAILABLE,
                        "SOAP Fault: " + UrlSanitizer.sanitizeText(faultText, password)));
            }
            if (res.statusCode < 200 || res.statusCode >= 300) {
                throw new OnvifException(CameraError.of(CameraError.Code.ONVIF_UNAVAILABLE, "ONVIF HTTP " + res.statusCode));
            }
            return doc;
        } catch (OnvifException oe) {
            throw oe;
        } catch (SSLException ssle) {
            throw new OnvifException(CameraError.of(CameraError.Code.CERTIFICATE_ERROR, ssle.getMessage()));
        } catch (SocketTimeoutException ste) {
            throw new OnvifException(CameraError.of(CameraError.Code.TIMEOUT, "Timeout SOAP ONVIF"));
        } catch (IOException ioe) {
            throw new OnvifException(CameraError.of(CameraError.Code.ONVIF_UNAVAILABLE,
                    UrlSanitizer.sanitizeText(ioe.getMessage(), password)));
        } catch (Exception e) {
            throw new OnvifException(CameraError.of(CameraError.Code.UNKNOWN,
                    UrlSanitizer.sanitizeText(e.getMessage(), password)));
        }
    }

    private static final class SoapHttpResult {
        int statusCode;
        String wwwAuthenticate;
        byte[] body;
    }

    private SoapHttpResult executeHttpPost(String targetUrl, String soapAction, byte[] payload,
                                           String authorizationHeader) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(targetUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/soap+xml; charset=utf-8; action=\"" + soapAction + "\"");
            conn.setRequestProperty("User-Agent", "CamLibre/1.1.0");
            if (authorizationHeader != null) {
                conn.setRequestProperty("Authorization", authorizationHeader);
            }
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
                os.flush();
            }
            SoapHttpResult res = new SoapHttpResult();
            res.statusCode = conn.getResponseCode();
            res.wwwAuthenticate = conn.getHeaderField("WWW-Authenticate");
            InputStream stream = (res.statusCode >= 200 && res.statusCode < 400)
                    ? conn.getInputStream()
                    : conn.getErrorStream();
            res.body = readBounded(stream, OnvifXmlSecurity.MAX_XML_BYTES);
            return res;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static byte[] readBounded(InputStream is, int maxBytes) throws IOException {
        if (is == null) return new byte[0];
        ByteArrayOutputStream baos = new ByteArrayOutputStream(4096);
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) {
            if (baos.size() + n > maxBytes) {
                throw new IOException("Respuesta SOAP ONVIF excede límite máximo (" + maxBytes + " bytes)");
            }
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }

    private static int parseIntSafe(String s, int fallback) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return fallback; }
    }

    private static float parseFloatSafe(String s, float fallback) {
        try { return Float.parseFloat(s.trim()); } catch (Exception e) { return fallback; }
    }
}
