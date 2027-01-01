package com.camlibre.app.protocol;

import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.engine.ConnectionState;
import com.camlibre.app.engine.ProbeResult;
import com.camlibre.app.engine.ProtocolAdapter;
import com.camlibre.app.model.CameraProfile;

import java.util.List;
import java.util.Locale;

/**
 * ProtocolAdapter integrating RTSP & RTSPS Engine 2.0 into Universal Camera Engine.
 */
public class RtspAdapter implements ProtocolAdapter {

    private final CameraProtocol protocol;

    public RtspAdapter(CameraProtocol protocol) {
        this.protocol = (protocol == CameraProtocol.RTSPS) ? CameraProtocol.RTSPS : CameraProtocol.RTSP;
    }

    @Override
    public CameraProtocol getProtocol() {
        return protocol;
    }

    @Override
    public ProbeResult probe(CameraProfile profile, int timeoutMs) {
        String url = resolveUrl(profile, true);
        if (url.isEmpty()) {
            return ProbeResult.fail(protocol, CameraError.of(CameraError.Code.RTSP_DISABLED, "URL RTSP vacía"));
        }
        RtspClient client = new RtspClient(url, profile.username, profile.password, NOOP_LISTENER);
        return client.probe(timeoutMs);
    }

    @Override
    public StreamHandle startStream(CameraProfile profile, boolean preferMainStream, StreamSink sink) {
        RtspLiveHandle handle = new RtspLiveHandle(profile, preferMainStream, sink);
        handle.launch(preferMainStream);
        return handle;
    }

    private static String resolveUrl(CameraProfile profile, boolean mainStream) {
        if (!mainStream && profile.secondaryStreamUrl != null && !profile.secondaryStreamUrl.trim().isEmpty()) {
            return profile.secondaryStreamUrl.trim();
        }
        if (profile.streamUrl != null && !profile.streamUrl.trim().isEmpty()) {
            return profile.streamUrl.trim();
        }
        return "";
    }

    private static final RtspClient.Listener NOOP_LISTENER = new RtspClient.Listener() {
        @Override public void onStatus(String s) {}
        @Override public void onReconnecting(int a) {}
        @Override public void onCodecDetected(boolean h, List<byte[]> ps) {}
        @Override public void onVideoNal(byte[] d, boolean k, boolean h) {}
        @Override public void onError(String m, boolean p) {}
    };

    private final class RtspLiveHandle implements StreamHandle {
        private final CameraProfile profile;
        private final StreamSink sink;
        private volatile RtspClient client;
        private volatile CameraCapabilities capabilities;

        RtspLiveHandle(CameraProfile profile, boolean preferMainStream, StreamSink sink) {
            this.profile = profile;
            this.sink = sink;
            boolean hasSub = profile.secondaryStreamUrl != null && !profile.secondaryStreamUrl.trim().isEmpty();
            boolean tls = resolveUrl(profile, preferMainStream).toLowerCase(Locale.US).startsWith("rtsps://");
            this.capabilities = CameraCapabilities.builder()
                    .video(true)
                    .audio(false)
                    .snapshots(true)
                    .recording(true)
                    .qualitySelection(hasSub)
                    .secondaryStream(hasSub)
                    .authentication(true)
                    .secureTransport(tls)
                    .build();
        }

        synchronized void launch(boolean mainStream) {
            if (client != null) {
                client.stop();
                client = null;
            }
            String url = resolveUrl(profile, mainStream);
            sink.onCapabilitiesUpdated(capabilities);
            sink.onState(ConnectionState.CONNECTING, "Conectando " + protocol.id + "...");
            client = new RtspClient(url, profile.username, profile.password, new RtspClient.Listener() {
                private boolean audioDetected = false;

                @Override public void onStatus(String status) {
                    sink.onState(ConnectionState.NEGOTIATING, status);
                }
                @Override public void onReconnecting(int attempt) {
                    sink.onReconnecting(attempt);
                }
                @Override public void onCodecDetected(boolean isHevc, List<byte[]> initialParamSets) {
                    sink.onStreamInfo(0, 0, 0, isHevc ? "H.265" : "H.264");
                }
                @Override public void onVideoNal(byte[] annexBData, boolean isKeyFrame, boolean isHevc) {
                    sink.onEncodedVideo(annexBData, isKeyFrame, isHevc);
                }
                @Override public void onAudioFrame(byte[] payload, boolean isMuLaw) {
                    if (!audioDetected) {
                        audioDetected = true;
                        capabilities = CameraCapabilities.builder()
                                .video(true).audio(true).snapshots(true).recording(true)
                                .qualitySelection(capabilities.qualitySelection)
                                .secondaryStream(capabilities.secondaryStream)
                                .authentication(true).secureTransport(capabilities.secureTransport)
                                .build();
                        sink.onCapabilitiesUpdated(capabilities);
                    }
                    sink.onG711Audio(payload, isMuLaw);
                }
                @Override public void onError(String message, boolean permanent) {
                    CameraError.Code code = message.contains("401") || message.contains("403")
                            ? CameraError.Code.AUTH_FAILED
                            : (message.contains("404") ? CameraError.Code.RTSP_DISABLED
                            : (message.contains("certificado") || message.contains("TLS") ? CameraError.Code.CERTIFICATE_ERROR
                            : (permanent ? CameraError.Code.STREAM_INCOMPATIBLE : CameraError.Code.NETWORK_ERROR)));
                    sink.onError(new CameraError(code, message, message));
                }
            });
            client.start();
        }

        @Override
        public boolean selectStream(boolean mainStream) {
            if (!capabilities.secondaryStream) return false;
            launch(mainStream);
            return true;
        }

        @Override
        public CameraCapabilities getCapabilities() {
            return capabilities;
        }

        @Override
        public synchronized void stop() {
            if (client != null) {
                client.stop();
                client = null;
            }
        }
    }
}
