package com.camlibre.app.engine;

import android.graphics.Bitmap;
import android.view.Surface;

import com.camlibre.app.diagnostics.SessionDiagnostics;
import com.camlibre.app.media.HardwareVideoDecoder;
import com.camlibre.app.model.CameraProfile;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Encapsulates a single active camera session (protocol adapter + MediaPipeline +
 * ConnectionStateMachine + SessionDiagnostics).
 *
 * Designed as an isolated per-camera object so Mission 03 can host multiple
 * concurrent CameraSession instances without rewriting protocol or UI plumbing.
 */
public class CameraSession {

    public interface Callback {
        void onStateChanged(ConnectionState state, String detail);
        void onCapabilitiesChanged(CameraCapabilities capabilities);
        void onFirstFrameRendered(String codec, int width, int height);
        void onStats(int fps, int kbps, String codec, int width, int height);
        void onBitmapFrame(Bitmap bitmap, int width, int height);
        void onError(CameraError error);
        void onRecordingStateChanged(String state);
    }

    private final CameraProfile profile;
    private final CameraProtocol activeProtocol;
    private final ProtocolAdapter adapter;
    private final MediaPipeline mediaPipeline;
    private final ConnectionStateMachine stateMachine = new ConnectionStateMachine();
    private final SessionDiagnostics diagnostics = new SessionDiagnostics();
    private final Callback callback;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private volatile ProtocolAdapter.StreamHandle streamHandle;
    private volatile CameraCapabilities capabilities = CameraCapabilities.none();
    private volatile boolean preferMainStream;

    public CameraSession(CameraProfile profile, CameraProtocol activeProtocol, ProtocolAdapter adapter,
                         Surface surface, boolean preferMainStream, Callback callback) {
        this.profile = profile;
        this.activeProtocol = activeProtocol;
        this.adapter = adapter;
        this.preferMainStream = preferMainStream;
        this.callback = callback;
        this.diagnostics.reset(activeProtocol.id);

        this.stateMachine.addListener((from, to, reason) -> {
            diagnostics.setConnectionState(to.label);
            if (callback != null && !closed.get()) {
                callback.onStateChanged(to, reason);
            }
        });

        this.mediaPipeline = new MediaPipeline(surface, new MediaPipeline.Listener() {
            @Override
            public void onFirstFrameRendered(String codecName, int width, int height) {
                if (closed.get()) return;
                diagnostics.setCodecAndResolution(codecName, width, height);
                stateMachine.transition(ConnectionState.STREAMING, "En vivo (" + codecName + ")");
                if (callback != null) callback.onFirstFrameRendered(codecName, width, height);
            }

            @Override
            public void onResolutionChanged(int width, int height, String codecName) {
                if (closed.get()) return;
                diagnostics.setCodecAndResolution(codecName, width, height);
                diagnostics.logEvent("Resolución real: " + width + "x" + height + " (" + codecName + ")");
            }

            @Override
            public void onStats(int renderedFps, int receivedKbps, String codecName, int width, int height) {
                if (closed.get()) return;
                diagnostics.updateLiveStats(renderedFps, receivedKbps, codecName);
                diagnostics.setCodecAndResolution(codecName, width, height);
                if (callback != null) callback.onStats(renderedFps, receivedKbps, codecName, width, height);
            }

            @Override
            public void onBitmapFrame(Bitmap bitmap, int width, int height) {
                if (closed.get()) return;
                if (callback != null) callback.onBitmapFrame(bitmap, width, height);
            }

            @Override
            public void onMediaError(String message) {
                if (closed.get()) return;
                diagnostics.recordMediaError(message);
            }

            @Override
            public void onFrameDropped() {
                if (closed.get()) return;
                diagnostics.incrementDroppedFrames();
            }

            @Override
            public void onRecordingStateChanged(String state) {
                if (closed.get()) return;
                diagnostics.setRecordingState(state);
                if (callback != null) callback.onRecordingStateChanged(state);
            }
        });
    }

    void rejectUnauthorizedEndpoint() {
        CameraError error = CameraError.of(CameraError.Code.UNAUTHORIZED_ENDPOINT, "Remote access policy");
        stateMachine.transition(ConnectionState.ERROR, error.userMessage);
        if (callback != null) callback.onError(error);
    }

    public synchronized void start() {
        if (closed.get() || streamHandle != null) return;
        stateMachine.transition(ConnectionState.CONNECTING, "Iniciando " + activeProtocol.displayName);
        streamHandle = adapter.startStream(profile, preferMainStream, new ProtocolAdapter.StreamSink() {
            @Override public void onState(ConnectionState state, String detail) {
                if (!closed.get()) stateMachine.transition(state, detail);
            }

            @Override public void onCapabilitiesUpdated(CameraCapabilities caps) {
                if (closed.get() || caps == null) return;
                capabilities = caps;
                if (callback != null) callback.onCapabilitiesChanged(caps);
            }

            @Override public void onStreamInfo(int width, int height, int fps, String codecHint) {
                if (closed.get()) return;
                mediaPipeline.setDimensionsHint(width, height);
                diagnostics.setCodecAndResolution(codecHint, width, height);
            }

            @Override public void onEncodedVideo(byte[] annexBData, boolean isKeyFrame, boolean isHevc) {
                if (!closed.get()) mediaPipeline.feedEncodedVideo(annexBData, isHevc);
            }

            @Override public void onDecodedBitmap(Bitmap bitmap, int width, int height) {
                if (!closed.get()) mediaPipeline.feedBitmap(bitmap, width, height);
            }

            @Override public void onAdpcmAudio(byte[] adpcmPayload) {
                if (!closed.get()) mediaPipeline.feedAdpcmAudio(adpcmPayload);
            }

            @Override public void onG711Audio(byte[] payload, boolean isMuLaw) {
                if (!closed.get()) mediaPipeline.feedG711Audio(payload, isMuLaw);
            }

            @Override public void onMjpegStats(int fps, int kbps) {
                if (!closed.get()) mediaPipeline.feedMjpegStats(fps, kbps);
            }

            @Override public void onReconnecting(int attempt) {
                if (closed.get()) return;
                diagnostics.incrementReconnections();
                mediaPipeline.resetAudioState();
                stateMachine.transition(ConnectionState.RECONNECTING, "Intento #" + attempt);
            }

            @Override public void onError(CameraError error) {
                if (closed.get() || error == null) return;
                diagnostics.recordError(error.userMessage + (error.technicalDetail.isEmpty() ? "" : " [" + error.technicalDetail + "]"));
                ConnectionState targetState = error.isAuthFailure()
                        ? ConnectionState.AUTH_FAILED
                        : (error.code == CameraError.Code.FIRMWARE_UNSUPPORTED || error.code == CameraError.Code.CLOUD_DEPENDENT
                        ? ConnectionState.UNSUPPORTED
                        : ConnectionState.ERROR);
                stateMachine.transition(targetState, error.userMessage);
                if (callback != null) callback.onError(error);
            }
        });
        if (streamHandle != null && streamHandle.getCapabilities() != null) {
            capabilities = streamHandle.getCapabilities();
            if (callback != null) callback.onCapabilitiesChanged(capabilities);
        }
    }

    public CameraProfile getProfile() { return profile; }
    public CameraProtocol getActiveProtocol() { return activeProtocol; }
    public CameraCapabilities getCapabilities() { return capabilities; }
    public ConnectionState getState() { return stateMachine.getState(); }
    public SessionDiagnostics getDiagnostics() { return diagnostics; }
    public boolean isClosed() { return closed.get(); }
    public void setEncodedFrameTap(MediaPipeline.EncodedFrameTap tap) { mediaPipeline.setEncodedFrameTap(tap); }

    public boolean sendPtz(ProtocolAdapter.PtzCommand cmd) {
        ProtocolAdapter.StreamHandle h = streamHandle;
        return !closed.get() && h != null && capabilities.ptz && h.sendPtz(cmd);
    }

    public boolean sendLight(ProtocolAdapter.LightSetting setting) {
        ProtocolAdapter.StreamHandle h = streamHandle;
        return !closed.get() && h != null && capabilities.lightControl && h.sendLight(setting);
    }

    public List<ProtocolAdapter.PtzPreset> getPresets() {
        ProtocolAdapter.StreamHandle h = streamHandle;
        return (!closed.get() && h != null && capabilities.presets) ? h.getPresets() : Collections.emptyList();
    }

    public boolean gotoPreset(String token) {
        ProtocolAdapter.StreamHandle h = streamHandle;
        return !closed.get() && h != null && capabilities.presets && h.gotoPreset(token);
    }

    public boolean selectStream(boolean mainStream) {
        ProtocolAdapter.StreamHandle h = streamHandle;
        if (closed.get() || h == null) return false;
        this.preferMainStream = mainStream;
        diagnostics.logEvent("Cambio de stream a " + (mainStream ? "Principal (HD)" : "Secundario (SD)"));
        return h.selectStream(mainStream);
    }

    public void setAudioMuted(boolean muted) {
        mediaPipeline.setMuted(muted);
        diagnostics.logEvent(muted ? "Audio silenciado" : "Audio activado");
    }

    public boolean isAudioMuted() {
        return mediaPipeline.isMuted();
    }

    public Bitmap getLatestBitmap() {
        return mediaPipeline.getLatestBitmap();
    }

    public boolean isRecording() {
        return mediaPipeline.isRecording();
    }

    public boolean startRecording(File outputFile) {
        return !closed.get() && capabilities.recording && mediaPipeline.startRecording(outputFile);
    }

    public HardwareVideoDecoder.RecordingResult stopRecording() {
        return mediaPipeline.stopRecording();
    }

    public synchronized void close() {
        if (!closed.compareAndSet(false, true)) return;
        ProtocolAdapter.StreamHandle h = streamHandle;
        streamHandle = null;
        if (h != null) {
            try { h.stop(); } catch (Exception ignored) {}
        }
        mediaPipeline.release();
        stateMachine.transition(ConnectionState.DISCONNECTED, "Sesión cerrada");
    }
}
