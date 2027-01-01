package com.camlibre.app.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Structured result of probing a camera during onboarding or protocol selection.
 */
public final class ProbeResult {
    public final boolean success;
    public final CameraProtocol protocol;
    public final String manufacturer;
    public final String model;
    public final String firmwareVersion;
    public final String serialNumber;
    public final String resolvedEndpoint;
    public final CameraCapabilities capabilities;
    public final List<StreamDescriptor> streams;
    public final CameraError error;
    public final boolean streamVerified;

    private ProbeResult(Builder b) {
        this.success = b.success;
        this.protocol = b.protocol;
        this.manufacturer = b.manufacturer;
        this.model = b.model;
        this.firmwareVersion = b.firmwareVersion;
        this.serialNumber = b.serialNumber;
        this.resolvedEndpoint = b.resolvedEndpoint;
        this.capabilities = b.capabilities != null ? b.capabilities : CameraCapabilities.none();
        this.streams = Collections.unmodifiableList(new ArrayList<>(b.streams));
        this.error = b.error;
        this.streamVerified = b.streamVerified;
    }

    public StreamDescriptor getMainStream() {
        for (StreamDescriptor s : streams) {
            if (s.isMainStream) return s;
        }
        return streams.isEmpty() ? null : streams.get(0);
    }

    public StreamDescriptor getSecondaryStream() {
        for (StreamDescriptor s : streams) {
            if (!s.isMainStream) return s;
        }
        return streams.size() > 1 ? streams.get(1) : null;
    }

    public static Builder ok(CameraProtocol protocol) {
        return new Builder(true, protocol);
    }

    public static ProbeResult fail(CameraProtocol protocol, CameraError error) {
        return new Builder(false, protocol).error(error).build();
    }

    public static final class Builder {
        private final boolean success;
        private final CameraProtocol protocol;
        private String manufacturer = "";
        private String model = "";
        private String firmwareVersion = "";
        private String serialNumber = "";
        private String resolvedEndpoint = "";
        private CameraCapabilities capabilities = CameraCapabilities.none();
        private final List<StreamDescriptor> streams = new ArrayList<>();
        private CameraError error;
        private boolean streamVerified = false;

        public Builder(boolean success, CameraProtocol protocol) {
            this.success = success;
            this.protocol = protocol;
        }

        public Builder manufacturer(String v) { this.manufacturer = v != null ? v : ""; return this; }
        public Builder model(String v) { this.model = v != null ? v : ""; return this; }
        public Builder firmwareVersion(String v) { this.firmwareVersion = v != null ? v : ""; return this; }
        public Builder serialNumber(String v) { this.serialNumber = v != null ? v : ""; return this; }
        public Builder resolvedEndpoint(String v) { this.resolvedEndpoint = v != null ? v : ""; return this; }
        public Builder capabilities(CameraCapabilities c) { this.capabilities = c; return this; }
        public Builder addStream(StreamDescriptor s) { if (s != null) this.streams.add(s); return this; }
        public Builder streams(List<StreamDescriptor> list) { if (list != null) this.streams.addAll(list); return this; }
        public Builder error(CameraError e) { this.error = e; return this; }
        public Builder streamVerified(boolean v) { this.streamVerified = v; return this; }

        public ProbeResult build() {
            return new ProbeResult(this);
        }
    }
}
