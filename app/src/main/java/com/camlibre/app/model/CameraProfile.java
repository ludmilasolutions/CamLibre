package com.camlibre.app.model;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

public class CameraProfile {
    public static final String PROTO_V380 = "V380";
    public static final String PROTO_RTSP = "RTSP";
    public static final String PROTO_MJPEG = "MJPEG";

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
    }

    public String getSubtitle() {
        if (PROTO_V380.equals(protocol)) {
            String idPart = (deviceId != null && !deviceId.isEmpty()) ? " • ID " + deviceId : "";
            return "V380 Pro • " + ip + ":" + port + idPart;
        } else if (PROTO_RTSP.equals(protocol)) {
            return "RTSP • " + (streamUrl != null && !streamUrl.isEmpty() ? streamUrl : (ip + ":" + port));
        } else {
            return "HTTP/MJPEG • " + (streamUrl != null && !streamUrl.isEmpty() ? streamUrl : (ip + ":" + port));
        }
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name);
        o.put("protocol", protocol);
        o.put("ip", ip);
        o.put("port", port);
        o.put("deviceId", deviceId);
        o.put("username", username);
        o.put("password", password);
        o.put("streamUrl", streamUrl);
        o.put("mac", mac);
        o.put("hdQuality", hdQuality);
        o.put("ptzEnabled", ptzEnabled);
        return o;
    }

    public static CameraProfile fromJson(JSONObject o) {
        CameraProfile p = new CameraProfile();
        p.id = o.optString("id", UUID.randomUUID().toString());
        p.name = o.optString("name", "Cámara");
        p.protocol = o.optString("protocol", PROTO_V380);
        p.ip = o.optString("ip", "");
        p.port = o.optInt("port", PROTO_V380.equals(p.protocol) ? 8800 : 554);
        p.deviceId = o.optString("deviceId", "");
        p.username = o.optString("username", "admin");
        p.password = o.optString("password", "");
        p.streamUrl = o.optString("streamUrl", "");
        p.mac = o.optString("mac", "");
        p.hdQuality = o.optBoolean("hdQuality", true);
        p.ptzEnabled = o.optBoolean("ptzEnabled", true);
        return p;
    }
}
