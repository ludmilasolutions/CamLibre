package com.camlibre.app.engine;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Declares verified or protocol-level real capabilities of a camera session.
 * UI controls MUST bind strictly to these capability flags so unsupported
 * buttons are never displayed.
 */
public final class CameraCapabilities {
    public final boolean video;
    public final boolean audio;
    public final boolean twoWayAudio;
    public final boolean ptz;
    public final boolean zoom;
    public final boolean presets;
    public final boolean snapshots;
    public final boolean recording;
    public final boolean lightControl;
    public final boolean qualitySelection;
    public final boolean secondaryStream;
    public final boolean events;
    public final boolean configuration;
    public final boolean authentication;
    public final boolean secureTransport;

    private CameraCapabilities(Builder b) {
        this.video = b.video;
        this.audio = b.audio;
        this.twoWayAudio = b.twoWayAudio;
        this.ptz = b.ptz;
        this.zoom = b.zoom;
        this.presets = b.presets;
        this.snapshots = b.snapshots;
        this.recording = b.recording;
        this.lightControl = b.lightControl;
        this.qualitySelection = b.qualitySelection;
        this.secondaryStream = b.secondaryStream;
        this.events = b.events;
        this.configuration = b.configuration;
        this.authentication = b.authentication;
        this.secureTransport = b.secureTransport;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static CameraCapabilities none() {
        return new Builder().build();
    }

    public String toShortSummary() {
        StringBuilder sb = new StringBuilder();
        if (video) append(sb, "Video");
        if (audio) append(sb, "Audio");
        if (ptz) append(sb, "PTZ");
        if (zoom) append(sb, "Zoom");
        if (presets) append(sb, "Presets");
        if (lightControl) append(sb, "Luz");
        if (recording) append(sb, "MP4");
        if (snapshots) append(sb, "Fotos");
        if (secondaryStream || qualitySelection) append(sb, "HD/SD");
        if (secureTransport) append(sb, "TLS");
        return sb.length() > 0 ? sb.toString() : "Sin capacidades verificadas";
    }

    private static void append(StringBuilder sb, String tag) {
        if (sb.length() > 0) sb.append(" • ");
        sb.append(tag);
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("video", video);
        o.put("audio", audio);
        o.put("twoWayAudio", twoWayAudio);
        o.put("ptz", ptz);
        o.put("zoom", zoom);
        o.put("presets", presets);
        o.put("snapshots", snapshots);
        o.put("recording", recording);
        o.put("lightControl", lightControl);
        o.put("qualitySelection", qualitySelection);
        o.put("secondaryStream", secondaryStream);
        o.put("events", events);
        o.put("configuration", configuration);
        o.put("authentication", authentication);
        o.put("secureTransport", secureTransport);
        return o;
    }

    public static CameraCapabilities fromJson(JSONObject o) {
        if (o == null) return none();
        return new Builder()
                .video(o.optBoolean("video", false))
                .audio(o.optBoolean("audio", false))
                .twoWayAudio(o.optBoolean("twoWayAudio", false))
                .ptz(o.optBoolean("ptz", false))
                .zoom(o.optBoolean("zoom", false))
                .presets(o.optBoolean("presets", false))
                .snapshots(o.optBoolean("snapshots", false))
                .recording(o.optBoolean("recording", false))
                .lightControl(o.optBoolean("lightControl", false))
                .qualitySelection(o.optBoolean("qualitySelection", false))
                .secondaryStream(o.optBoolean("secondaryStream", false))
                .events(o.optBoolean("events", false))
                .configuration(o.optBoolean("configuration", false))
                .authentication(o.optBoolean("authentication", false))
                .secureTransport(o.optBoolean("secureTransport", false))
                .build();
    }

    public static final class Builder {
        private boolean video;
        private boolean audio;
        private boolean twoWayAudio;
        private boolean ptz;
        private boolean zoom;
        private boolean presets;
        private boolean snapshots;
        private boolean recording;
        private boolean lightControl;
        private boolean qualitySelection;
        private boolean secondaryStream;
        private boolean events;
        private boolean configuration;
        private boolean authentication;
        private boolean secureTransport;

        public Builder video(boolean v) { this.video = v; return this; }
        public Builder audio(boolean v) { this.audio = v; return this; }
        public Builder twoWayAudio(boolean v) { this.twoWayAudio = v; return this; }
        public Builder ptz(boolean v) { this.ptz = v; return this; }
        public Builder zoom(boolean v) { this.zoom = v; return this; }
        public Builder presets(boolean v) { this.presets = v; return this; }
        public Builder snapshots(boolean v) { this.snapshots = v; return this; }
        public Builder recording(boolean v) { this.recording = v; return this; }
        public Builder lightControl(boolean v) { this.lightControl = v; return this; }
        public Builder qualitySelection(boolean v) { this.qualitySelection = v; return this; }
        public Builder secondaryStream(boolean v) { this.secondaryStream = v; return this; }
        public Builder events(boolean v) { this.events = v; return this; }
        public Builder configuration(boolean v) { this.configuration = v; return this; }
        public Builder authentication(boolean v) { this.authentication = v; return this; }
        public Builder secureTransport(boolean v) { this.secureTransport = v; return this; }

        public CameraCapabilities build() {
            return new CameraCapabilities(this);
        }
    }
}
