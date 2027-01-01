package com.camlibre.app.model;

import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.security.UrlSanitizer;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

public class CameraProfile {
    public static final String PROTO_ONVIF = "ONVIF";
    public static final String PROTO_RTSPS = "RTSPS";
    public static final String PROTO_V380 = "V380";
    public static final String PROTO_RTSP = "RTSP";
    public static final String PROTO_MJPEG = "MJPEG";
    public static final int CURRENT_SCHEMA_VERSION = 2;

    public static final String STATUS_CONNECTED = "CONNECTED";
    public static final String STATUS_OFFLINE = "OFFLINE";
    public static final String STATUS_UNVERIFIED = "UNVERIFIED";
    public static final String STATUS_AUTH_ERROR = "AUTH_ERROR";
    public static final String STATUS_INCOMPATIBLE = "INCOMPATIBLE";

    public String id;
    public String name;
    public String protocol;
    public String ip;
    public int port;
    public String deviceId;
    public String username;
    public String password;
    public String streamUrl;
    public String secondaryStreamUrl;
    public String snapshotUrl;
    public String onvifEndpoint;
    public String profileToken;
    public String manufacturer;
    public String model;
    public String firmwareVersion;
    public String lastSuccessfulProtocol;
    public String mac;
    public boolean hdQuality;
    public boolean ptzEnabled;
    public CameraCapabilities verifiedCapabilities;
    public boolean credentialDecryptFailed;

    // Mission 02 UX organization & real-state metadata (backwards-compatible optional fields)
    public boolean favorite;
    public String location;
    public String lastKnownResolution;
    public String lastKnownStatus;
    public long lastConnectedAt;

    public CameraProfile() {
        this.id = UUID.randomUUID().toString();
        this.name = "Mi Cámara";
        this.protocol = PROTO_V380;
        this.ip = "";
        this.port = 8800;
        this.deviceId = "";
        this.username = "admin";
        this.password = "";
        this.streamUrl = "";
        this.secondaryStreamUrl = "";
        this.snapshotUrl = "";
        this.onvifEndpoint = "";
        this.profileToken = "";
        this.manufacturer = "";
        this.model = "";
        this.firmwareVersion = "";
        this.lastSuccessfulProtocol = "";
        this.mac = "";
        this.hdQuality = true;
        this.ptzEnabled = true;
        this.verifiedCapabilities = null;
        this.credentialDecryptFailed = false;
        this.favorite = false;
        this.location = "";
        this.lastKnownResolution = "";
        this.lastKnownStatus = STATUS_UNVERIFIED;
        this.lastConnectedAt = 0L;
    }

    public CameraProtocol getCameraProtocol() {
        return CameraProtocol.fromId(protocol);
    }

    /**
     * Strips any credentials embedded in streamUrl/secondaryStreamUrl/onvifEndpoint
     * and promotes them into username/password fields if those fields are empty/default.
     */
    public void normalizeCredentialsFromUrl() {
        if (streamUrl != null && !streamUrl.trim().isEmpty()) {
            UrlSanitizer.ParsedUrl parsed = UrlSanitizer.extractAndStripCredentials(streamUrl);
            if (parsed.hadEmbeddedCredentials) {
                this.streamUrl = parsed.cleanUrl;
                if ((this.username == null || this.username.isEmpty() || "admin".equals(this.username))
                        && !parsed.username.isEmpty()) {
                    this.username = parsed.username;
                }
                if ((this.password == null || this.password.isEmpty()) && !parsed.password.isEmpty()) {
                    this.password = parsed.password;
                }
            }
        }
        if (secondaryStreamUrl != null && !secondaryStreamUrl.trim().isEmpty()) {
            this.secondaryStreamUrl = UrlSanitizer.extractAndStripCredentials(secondaryStreamUrl).cleanUrl;
        }
        if (snapshotUrl != null && !snapshotUrl.trim().isEmpty()) {
            this.snapshotUrl = UrlSanitizer.extractAndStripCredentials(snapshotUrl).cleanUrl;
        }
        if (onvifEndpoint != null && !onvifEndpoint.trim().isEmpty()) {
            this.onvifEndpoint = UrlSanitizer.extractAndStripCredentials(onvifEndpoint).cleanUrl;
        }
    }

    /**
     * Always returns a credential-safe subtitle suitable for UI display.
     */
    public String getSubtitle() {
        String modelTag = (manufacturer != null && !manufacturer.isEmpty())
                ? (manufacturer + (model != null && !model.isEmpty() ? " " + model : "") + " • ")
                : "";
        if (PROTO_ONVIF.equals(protocol)) {
            String target = (onvifEndpoint != null && !onvifEndpoint.isEmpty())
                    ? UrlSanitizer.maskUrl(onvifEndpoint)
                    : (ip + ":" + port);
            return "ONVIF • " + modelTag + target;
        } else if (PROTO_V380.equals(protocol)) {
            String idPart = (deviceId != null && !deviceId.isEmpty()) ? " • ID " + deviceId : "";
            return "V380 Pro • " + ip + ":" + port + idPart;
        } else if (PROTO_RTSP.equals(protocol) || PROTO_RTSPS.equals(protocol)) {
            String safeUrl = (streamUrl != null && !streamUrl.isEmpty())
                    ? UrlSanitizer.maskUrl(streamUrl)
                    : (ip + ":" + port);
            return protocol + " • " + modelTag + safeUrl;
        } else {
            String safeUrl = (streamUrl != null && !streamUrl.isEmpty())
                    ? UrlSanitizer.maskUrl(streamUrl)
                    : (ip + ":" + port);
            return "HTTP/MJPEG • " + modelTag + safeUrl;
        }
    }

    public String getTargetHost() {
        if (PROTO_V380.equals(protocol)) {
            return ip != null ? ip.trim() : "";
        }
        String host = UrlSanitizer.extractHost(onvifEndpoint);
        if (!host.isEmpty()) return host;
        host = UrlSanitizer.extractHost(streamUrl);
        return !host.isEmpty() ? host : (ip != null ? ip.trim() : "");
    }

    /**
     * Serializes metadata WITHOUT plaintext password; encrypted password is written separately by CameraStore.
     */
    public JSONObject toJsonWithEncryptedPassword(String encryptedPassword) throws JSONException {
        normalizeCredentialsFromUrl();
        JSONObject o = new JSONObject();
        o.put("schemaVersion", CURRENT_SCHEMA_VERSION);
        o.put("id", id);
        o.put("name", name);
        o.put("protocol", protocol);
        o.put("ip", ip);
        o.put("port", port);
        o.put("deviceId", deviceId);
        o.put("username", username);
        o.put("passwordEnc", encryptedPassword != null ? encryptedPassword : "");
        o.put("streamUrl", UrlSanitizer.extractAndStripCredentials(streamUrl).cleanUrl);
        o.put("secondaryStreamUrl", UrlSanitizer.extractAndStripCredentials(secondaryStreamUrl).cleanUrl);
        o.put("snapshotUrl", UrlSanitizer.extractAndStripCredentials(snapshotUrl).cleanUrl);
        o.put("onvifEndpoint", UrlSanitizer.extractAndStripCredentials(onvifEndpoint).cleanUrl);
        o.put("profileToken", profileToken != null ? profileToken : "");
        o.put("manufacturer", manufacturer != null ? manufacturer : "");
        o.put("model", model != null ? model : "");
        o.put("firmwareVersion", firmwareVersion != null ? firmwareVersion : "");
        o.put("lastSuccessfulProtocol", lastSuccessfulProtocol != null ? lastSuccessfulProtocol : "");
        o.put("mac", mac);
        o.put("hdQuality", hdQuality);
        o.put("ptzEnabled", ptzEnabled);
        o.put("favorite", favorite);
        o.put("location", location != null ? location : "");
        o.put("lastKnownResolution", lastKnownResolution != null ? lastKnownResolution : "");
        o.put("lastKnownStatus", lastKnownStatus != null ? lastKnownStatus : STATUS_UNVERIFIED);
        o.put("lastConnectedAt", lastConnectedAt);
        if (verifiedCapabilities != null) {
            o.put("verifiedCapabilities", verifiedCapabilities.toJson());
        }
        return o;
    }

    public static CameraProfile fromJsonBase(JSONObject o) {
        CameraProfile p = new CameraProfile();
        p.id = o.optString("id", UUID.randomUUID().toString());
        p.name = o.optString("name", "Cámara");
        p.protocol = o.optString("protocol", PROTO_V380);
        p.ip = o.optString("ip", "");
        p.port = o.optInt("port", PROTO_V380.equals(p.protocol) ? 8800 : (PROTO_ONVIF.equals(p.protocol) ? 80 : 554));
        p.deviceId = o.optString("deviceId", "");
        p.username = o.optString("username", "admin");
        p.password = "";
        p.streamUrl = o.optString("streamUrl", "");
        p.secondaryStreamUrl = o.optString("secondaryStreamUrl", "");
        p.snapshotUrl = o.optString("snapshotUrl", "");
        p.onvifEndpoint = o.optString("onvifEndpoint", "");
        p.profileToken = o.optString("profileToken", "");
        p.manufacturer = o.optString("manufacturer", "");
        p.model = o.optString("model", "");
        p.firmwareVersion = o.optString("firmwareVersion", "");
        p.lastSuccessfulProtocol = o.optString("lastSuccessfulProtocol", "");
        p.mac = o.optString("mac", "");
        p.hdQuality = o.optBoolean("hdQuality", true);
        p.ptzEnabled = o.optBoolean("ptzEnabled", true);
        p.favorite = o.optBoolean("favorite", false);
        p.location = o.optString("location", "");
        p.lastKnownResolution = o.optString("lastKnownResolution", "");
        p.lastKnownStatus = o.optString("lastKnownStatus", STATUS_UNVERIFIED);
        try {
            String tsStr = o.optString("lastConnectedAt", "0");
            p.lastConnectedAt = Long.parseLong(tsStr);
        } catch (Exception ignored) {
            p.lastConnectedAt = 0L;
        }
        if (o.has("verifiedCapabilities")) {
            try {
                JSONObject capsObj = o.optJSONObject("verifiedCapabilities");
                if (capsObj != null) {
                    p.verifiedCapabilities = CameraCapabilities.fromJson(capsObj);
                }
            } catch (Exception ignored) {}
        }
        return p;
    }
}
