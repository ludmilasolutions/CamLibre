package com.camlibre.app.engine;

import com.camlibre.app.model.CameraProfile;

import java.util.Collections;
import java.util.List;

/**
 * Contract implemented by every protocol adapter (ONVIF, RTSP/RTSPS, V380, HTTP/MJPEG).
 * Adding a new camera protocol only requires registering a new ProtocolAdapter
 * in CameraProfileRegistry without modifying MainActivity or StreamActivity.
 */
public interface ProtocolAdapter {

    enum PtzCommand { UP, DOWN, LEFT, RIGHT, ZOOM_IN, ZOOM_OUT, STOP }
    enum LightSetting { AUTO, ON, OFF }

    final class PtzPreset {
        public final String token;
        public final String name;

        public PtzPreset(String token, String name) {
            this.token = token != null ? token : "";
            this.name = (name != null && !name.isEmpty()) ? name : this.token;
        }
    }

    /**
     * Live handle returned by ProtocolAdapter.startStream(...).
     */
    interface StreamHandle {
        void stop();
        CameraCapabilities getCapabilities();
        default boolean sendPtz(PtzCommand command) { return false; }
        default boolean sendLight(LightSetting setting) { return false; }
        default List<PtzPreset> getPresets() { return Collections.emptyList(); }
        default boolean gotoPreset(String presetToken) { return false; }
        default boolean selectStream(boolean mainStream) { return false; }
    }

    interface StreamSink {
        void onState(ConnectionState state, String detail);
        void onCapabilitiesUpdated(CameraCapabilities capabilities);
        void onStreamInfo(int width, int height, int fps, String codecHint);
        void onEncodedVideo(byte[] annexBData, boolean isKeyFrame, boolean isHevc);
        void onDecodedBitmap(android.graphics.Bitmap bitmap, int width, int height);
        void onAdpcmAudio(byte[] adpcmPayload);
        void onG711Audio(byte[] payload, boolean isMuLaw);
        void onMjpegStats(int fps, int kbps);
        void onReconnecting(int attempt);
        void onError(CameraError error);
    }

    CameraProtocol getProtocol();

    /**
     * Synchronous bounded probe verifying reachability, credentials, real capabilities,
     * and stream URIs (called off the main thread).
     */
    ProbeResult probe(CameraProfile profile, int timeoutMs);

    /**
     * Starts an asynchronous live stream session feeding the given StreamSink.
     */
    StreamHandle startStream(CameraProfile profile, boolean preferMainStream, StreamSink sink);
}
