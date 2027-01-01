package com.camlibre.app.model;

import com.camlibre.app.security.UrlSanitizer;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

public class CameraProfile {
    public static final String PROTO_V380 = "V380";
    public static final String PROTO_RTSP = "RTSP";
    public static final String PROTO_MJPEG = "MJPEG";
    public static final int CURRENT_SCHEMA_VERSION = 2;

    public String id;
    public String name;
    public String protocol;
    public String ip;
    public int port;
    public String deviceId;
    public String username;
    public String password;
    public String streamUrl;
    public String mac;
    public boolean hdQuality;
    public boolean ptzEnabled;
    public boolean credentialDecryptFailed;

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
        this.mac = "";
        this.hdQuality = true;
        this.ptzEnabled = true;
        this.credentialDecryptFailed = false;
    }

    /**
     * Strips any credentials embedded in streamUrl (e.g. rtsp://user:pass@host/...)
     * and promotes them into username/password fields if those fields are empty/default.
     */
    public void normalizeCredentialsFromUrl() {
        if (streamUrl == null || streamUrl.trim().isEmpty()) return;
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

    /**
     * Always returns a credential-safe subtitle suitable for UI display.
     */
    public String getSubtitle() {
        if (PROTO_V380.equals(protocol)) {
            String idPart = (deviceId != null && !deviceId.isEmpty()) ? " • ID " + deviceId : "";
            return "V380 Pro • " + ip + ":" + port + idPart;
        } else if (PROTO_RTSP.equals(protocol)) {
            String safeUrl = (streamUrl != null && !streamUrl.isEmpty())
                    ? UrlSanitizer.maskUrl(streamUrl)
                    : (ip + ":" + port);
            return "RTSP • " + safeUrl;
        } else {
            String safeUrl = (streamUrl != null && !streamUrl.isEmpty())
                    ? UrlSanitizer.maskUrl(streamUrl)
                    : (ip + ":" + port);
            return "HTTP/MJPEG • " + safeUrl;
        }
    }

    public String getTargetHost() {
        if (PROTO_V380.equals(protocol)) {
            return ip != null ? ip.trim() : "";
        }
        String host = UrlSanitizer.extractHost(streamUrl);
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
        o.put("mac", mac);
        o.put("hdQuality", hdQuality);
        o.put("ptzEnabled", ptzEnabled);
        return o;
    }

    public static CameraProfile fromJsonBase(JSONObject o) {
        CameraProfile p = new CameraProfile();
        p.id = o.optString("id", UUID.randomUUID().toString());
        p.name = o.optString("name", "Cámara");
        p.protocol = o.optString("protocol", PROTO_V380);
        p.ip = o.optString("ip", "");
        p.port = o.optInt("port", PROTO_V380.equals(p.protocol) ? 8800 : 554);
        p.deviceId = o.optString("deviceId", "");
        p.username = o.optString("username", "admin");
        p.password = "";
        p.streamUrl = o.optString("streamUrl", "");
        p.mac = o.optString("mac", "");
        p.hdQuality = o.optBoolean("hdQuality", true);
        p.ptzEnabled = o.optBoolean("ptzEnabled", true);
        return p;
    }
}
