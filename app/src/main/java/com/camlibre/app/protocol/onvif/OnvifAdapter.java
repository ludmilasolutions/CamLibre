package com.camlibre.app.protocol.onvif;

import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.engine.ConnectionState;
import com.camlibre.app.engine.ProbeResult;
import com.camlibre.app.engine.ProtocolAdapter;
import com.camlibre.app.engine.StreamDescriptor;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.protocol.RtspClient;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ProtocolAdapter integrating ONVIF 1.0 (Device/Media/PTZ) with RTSP Engine 2.0 streaming.
 * Guarantees PTZ Stop is sent on control release, session cancel, or close.
 */
public class OnvifAdapter implements ProtocolAdapter {

    @Override
    public CameraProtocol getProtocol() {
        return CameraProtocol.ONVIF;
    }

    public static String resolveDeviceEndpoint(CameraProfile profile) {
        if (profile.onvifEndpoint != null && !profile.onvifEndpoint.trim().isEmpty()) {
            return profile.onvifEndpoint.trim();
        }
        String host = profile.ip != null ? profile.ip.trim() : "";
        int port = (profile.port > 0 && profile.port <= 65535 && profile.port != 554 && profile.port != 8800)
                ? profile.port : 80;
        if (host.contains(":") && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        return "http://" + host + ":" + port + "/onvif/device_service";
    }

    @Override
    public ProbeResult probe(CameraProfile profile, int timeoutMs) {
        String endpoint = resolveDeviceEndpoint(profile);
        try {
            OnvifClient client = new OnvifClient(endpoint, profile.username, profile.password, timeoutMs);
            client.syncSystemDateAndTime();
            OnvifClient.DeviceInfo info = client.getDeviceInformation();
            OnvifClient.ServiceEndpoints eps = client.getServicesAndCapabilities();
            if (eps.mediaUrl == null || eps.mediaUrl.isEmpty()) {
                return ProbeResult.fail(CameraProtocol.ONVIF,
                        CameraError.of(CameraError.Code.ONVIF_UNAVAILABLE, "El dispositivo no expone servicio Media ONVIF"));
            }
            List<StreamDescriptor> streams = client.getMediaProfilesAndUris(eps.mediaUrl);
            if (streams.isEmpty()) {
                return ProbeResult.fail(CameraProtocol.ONVIF,
                        CameraError.of(CameraError.Code.RTSP_DISABLED, "No se encontraron perfiles multimedia ONVIF"));
            }

            List<PtzPreset> presets = Collections.emptyList();
            if (eps.ptzUrl != null && !eps.ptzUrl.isEmpty()) {
                try {
                    presets = client.ptzGetPresets(eps.ptzUrl, streams.get(0).profileToken);
                } catch (Exception ignored) {}
            }

            CameraCapabilities caps = client.buildCapabilities(eps, streams, presets);
            return ProbeResult.ok(CameraProtocol.ONVIF)
                    .manufacturer(info.manufacturer)
                    .model(info.model)
                    .firmwareVersion(info.firmwareVersion)
                    .serialNumber(info.serialNumber)
                    .resolvedEndpoint(endpoint)
                    .capabilities(caps)
                    .streams(streams)
                    .streamVerified(true)
                    .build();
        } catch (OnvifClient.OnvifException oe) {
            return ProbeResult.fail(CameraProtocol.ONVIF, oe.error);
        } catch (Exception e) {
            return ProbeResult.fail(CameraProtocol.ONVIF,
                    CameraError.of(CameraError.Code.ONVIF_UNAVAILABLE, e.getMessage()));
        }
    }

    @Override
    public StreamHandle startStream(CameraProfile profile, boolean preferMainStream, StreamSink sink) {
        OnvifLiveHandle handle = new OnvifLiveHandle(profile, preferMainStream, sink);
        handle.start();
        return handle;
    }

    private static final class OnvifLiveHandle implements StreamHandle {
        private final CameraProfile profile;
        private final StreamSink sink;
        private final AtomicBoolean stopped = new AtomicBoolean(false);
        private final ExecutorService ptzExecutor = Executors.newSingleThreadExecutor(r -> new Thread(r, "Onvif-PTZ"));

        private volatile boolean usingMainStream;
        private volatile RtspClient activeRtsp;
        private volatile OnvifClient onvifClient;
        private volatile String ptzUrl = "";
        private volatile String activeProfileToken = "";
        private volatile String mainStreamUri = "";
        private volatile String subStreamUri = "";
        private volatile List<PtzPreset> cachedPresets = Collections.emptyList();
        private volatile CameraCapabilities capabilities = CameraCapabilities.builder().video(true).recording(true).snapshots(true).build();
        private volatile boolean ptzMoving = false;
        private Thread initThread;

        OnvifLiveHandle(CameraProfile profile, boolean preferMainStream, StreamSink sink) {
            this.profile = profile;
            this.usingMainStream = preferMainStream;
            this.sink = sink;
            if (profile.verifiedCapabilities != null) {
                this.capabilities = profile.verifiedCapabilities;
            }
            this.mainStreamUri = profile.streamUrl != null ? profile.streamUrl : "";
            this.subStreamUri = profile.secondaryStreamUrl != null ? profile.secondaryStreamUrl : "";
            this.activeProfileToken = profile.profileToken != null ? profile.profileToken : "";
        }

        void start() {
            initThread = new Thread(this::negotiateAndStream, "Onvif-SessionInit");
            initThread.start();
        }

        private void negotiateAndStream() {
            try {
                sink.onState(ConnectionState.AUTHENTICATING, "Consultando servicios ONVIF...");
                String endpoint = resolveDeviceEndpoint(profile);
                OnvifClient client = new OnvifClient(endpoint, profile.username, profile.password, 6000);
                client.syncSystemDateAndTime();
                OnvifClient.ServiceEndpoints eps = client.getServicesAndCapabilities();
                if (stopped.get()) return;

                sink.onState(ConnectionState.NEGOTIATING, "Obteniendo perfiles y URI RTSP real...");
                List<StreamDescriptor> streams = client.getMediaProfilesAndUris(eps.mediaUrl);
                if (stopped.get()) return;

                if (!streams.isEmpty()) {
                    mainStreamUri = streams.get(0).streamUri;
                    activeProfileToken = streams.get(0).profileToken;
                    if (streams.size() > 1) {
                        subStreamUri = streams.get(1).streamUri;
                    }
                }
                this.onvifClient = client;
                this.ptzUrl = eps.ptzUrl != null ? eps.ptzUrl : "";
                if (!ptzUrl.isEmpty() && !activeProfileToken.isEmpty()) {
                    try {
                        cachedPresets = client.ptzGetPresets(ptzUrl, activeProfileToken);
                    } catch (Exception ignored) {}
                }

                capabilities = client.buildCapabilities(eps, streams, cachedPresets);
                sink.onCapabilitiesUpdated(capabilities);

                String targetUri = (!usingMainStream && !subStreamUri.isEmpty()) ? subStreamUri : mainStreamUri;
                if (targetUri.isEmpty()) {
                    sink.onError(CameraError.of(CameraError.Code.RTSP_DISABLED, "ONVIF no devolvió una URI RTSP válida"));
                    return;
                }
                launchRtsp(targetUri);
            } catch (OnvifClient.OnvifException oe) {
                if (!stopped.get()) sink.onError(oe.error);
            } catch (Exception e) {
                if (!stopped.get()) {
                    sink.onError(CameraError.of(CameraError.Code.ONVIF_UNAVAILABLE, e.getMessage()));
                }
            }
        }

        private synchronized void launchRtsp(String uri) {
            if (stopped.get()) return;
            if (activeRtsp != null) {
                activeRtsp.stop();
                activeRtsp = null;
            }
            sink.onState(ConnectionState.BUFFERING, "Abriendo stream RTSP verificado por ONVIF...");
            activeRtsp = new RtspClient(uri, profile.username, profile.password, new RtspClient.Listener() {
                @Override public void onStatus(String status) {
                    if (!stopped.get()) sink.onState(ConnectionState.NEGOTIATING, status);
                }
                @Override public void onReconnecting(int attempt) {
                    if (!stopped.get()) sink.onReconnecting(attempt);
                }
                @Override public void onCodecDetected(boolean isHevc, List<byte[]> initialParamSets) {
                    if (!stopped.get()) sink.onStreamInfo(0, 0, 0, isHevc ? "H.265" : "H.264");
                }
                @Override public void onVideoNal(byte[] annexBData, boolean isKeyFrame, boolean isHevc) {
                    if (!stopped.get()) sink.onEncodedVideo(annexBData, isKeyFrame, isHevc);
                }
                @Override public void onAudioFrame(byte[] payload, boolean isMuLaw) {
                    if (!stopped.get()) sink.onG711Audio(payload, isMuLaw);
                }
                @Override public void onError(String message, boolean permanent) {
                    if (stopped.get()) return;
                    CameraError.Code code = message.contains("401") || message.contains("403")
                            ? CameraError.Code.AUTH_FAILED
                            : (message.contains("404") ? CameraError.Code.RTSP_DISABLED
                            : (message.contains("certificado") || message.contains("SSL") ? CameraError.Code.CERTIFICATE_ERROR
                            : CameraError.Code.NETWORK_ERROR));
                    sink.onError(new CameraError(code, message, message));
                }
            });
            activeRtsp.start();
        }

        @Override
        public boolean sendPtz(PtzCommand command) {
            if (stopped.get() || onvifClient == null || ptzUrl.isEmpty() || activeProfileToken.isEmpty()) {
                return false;
            }
            ptzExecutor.submit(() -> {
                try {
                    if (command == PtzCommand.STOP) {
                        ptzMoving = false;
                        onvifClient.ptzStop(ptzUrl, activeProfileToken);
                    } else {
                        float pan = 0f, tilt = 0f, zoom = 0f;
                        switch (command) {
                            case LEFT:     pan = -0.5f; break;
                            case RIGHT:    pan = 0.5f; break;
                            case UP:       tilt = 0.5f; break;
                            case DOWN:     tilt = -0.5f; break;
                            case ZOOM_IN:  zoom = 0.5f; break;
                            case ZOOM_OUT: zoom = -0.5f; break;
                            default: break;
                        }
                        ptzMoving = true;
                        onvifClient.ptzContinuousMove(ptzUrl, activeProfileToken, pan, tilt, zoom);
                    }
                } catch (Exception ignored) {}
            });
            return true;
        }

        @Override
        public List<PtzPreset> getPresets() {
            return cachedPresets;
        }

        @Override
        public boolean gotoPreset(String presetToken) {
            if (stopped.get() || onvifClient == null || ptzUrl.isEmpty() || activeProfileToken.isEmpty() || presetToken == null) {
                return false;
            }
            ptzExecutor.submit(() -> {
                try {
                    onvifClient.ptzGotoPreset(ptzUrl, activeProfileToken, presetToken);
                } catch (Exception ignored) {}
            });
            return true;
        }

        @Override
        public boolean selectStream(boolean mainStream) {
            String target = mainStream ? mainStreamUri : subStreamUri;
            if (target == null || target.isEmpty()) return false;
            this.usingMainStream = mainStream;
            launchRtsp(target);
            return true;
        }

        @Override
        public CameraCapabilities getCapabilities() {
            return capabilities;
        }

        @Override
        public void stop() {
            if (!stopped.compareAndSet(false, true)) return;
            if (ptzMoving && onvifClient != null && !ptzUrl.isEmpty() && !activeProfileToken.isEmpty()) {
                // Guarantee PTZ movement stops immediately on session close/cancel
                final OnvifClient c = onvifClient;
                final String url = ptzUrl;
                final String tok = activeProfileToken;
                new Thread(() -> {
                    try { c.ptzStop(url, tok); } catch (Exception ignored) {}
                }, "Onvif-PTZ-StopGuard").start();
            }
            if (activeRtsp != null) {
                activeRtsp.stop();
                activeRtsp = null;
            }
            if (initThread != null) initThread.interrupt();
            ptzExecutor.shutdownNow();
        }
    }
}
