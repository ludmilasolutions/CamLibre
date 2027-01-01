package com.camlibre.app.protocol;

import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.engine.ConnectionState;
import com.camlibre.app.engine.ProbeResult;
import com.camlibre.app.engine.ProtocolAdapter;
import com.camlibre.app.engine.StreamDescriptor;
import com.camlibre.app.model.CameraProfile;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * V380 Engine 2.0 ProtocolAdapter integrating V380Client into Universal Camera Engine.
 * Preserves authorized LAN authentication, audio, PTZ, light, and HD/SD controls
 * while declaring real capabilities and classifying firmware vs credential errors.
 */
public class V380Adapter implements ProtocolAdapter {

    @Override
    public CameraProtocol getProtocol() {
        return CameraProtocol.V380;
    }

    @Override
    public ProbeResult probe(CameraProfile profile, int timeoutMs) {
        String ip = profile.ip != null ? profile.ip.trim() : "";
        int port = (profile.port > 0 && profile.port <= 65535) ? profile.port : 8800;
        int devId = 0;
        try { devId = Integer.parseInt(profile.deviceId != null ? profile.deviceId.trim() : ""); } catch (Exception ignored) {}
        if (ip.isEmpty() || devId <= 0) {
            return ProbeResult.fail(CameraProtocol.V380,
                    CameraError.of(CameraError.Code.NOT_FOUND, "Se requiere IP y Device ID válido para V380"));
        }

        // Probe Stage 1 auth (v2 classic, then v31 if needed) without bypassing any auth
        try {
            AuthProbeOutcome outcome = probeAuthStage(ip, port, devId, profile.username, profile.password, 2, false, timeoutMs);
            if (!outcome.ok && outcome.retryExtended) {
                outcome = probeAuthStage(ip, port, devId, profile.username, profile.password, 31, true, timeoutMs);
            }
            if (!outcome.ok) {
                return ProbeResult.fail(CameraProtocol.V380, outcome.error);
            }

            CameraCapabilities caps = CameraCapabilities.builder()
                    .video(true)
                    .audio(true)
                    .ptz(outcome.hasPtz)
                    .snapshots(true)
                    .recording(true)
                    .lightControl(true)
                    .qualitySelection(true)
                    .secondaryStream(true)
                    .authentication(true)
                    .secureTransport(false)
                    .build();

            StreamDescriptor hd = new StreamDescriptor(
                    "v380-hd", "V380 HD", "v380://" + ip + ":" + port + "/" + devId + "?res=1", "",
                    "H264", "IMA-ADPCM", 1280, 720, 20, 0, true, "TCP-8800"
            );
            StreamDescriptor sd = new StreamDescriptor(
                    "v380-sd", "V380 SD", "v380://" + ip + ":" + port + "/" + devId + "?res=0", "",
                    "H264", "IMA-ADPCM", 640, 360, 20, 0, false, "TCP-8800"
            );

            return ProbeResult.ok(CameraProtocol.V380)
                    .manufacturer("Macrovideo / V380")
                    .model("V380 LAN (v" + outcome.version + ")")
                    .resolvedEndpoint(ip + ":" + port)
                    .capabilities(caps)
                    .addStream(hd)
                    .addStream(sd)
                    .streamVerified(true)
                    .build();
        } catch (SocketTimeoutException ste) {
            return ProbeResult.fail(CameraProtocol.V380, CameraError.of(CameraError.Code.TIMEOUT, "Timeout TCP " + ip + ":" + port));
        } catch (Exception e) {
            return ProbeResult.fail(CameraProtocol.V380, CameraError.of(CameraError.Code.OFFLINE, e.getMessage()));
        }
    }

    private static final class AuthProbeOutcome {
        boolean ok;
        boolean retryExtended;
        int version;
        boolean hasPtz;
        CameraError error;
    }

    private AuthProbeOutcome probeAuthStage(String ip, int port, int devId, String user, String pass,
                                            int versionByte, boolean extended, int timeoutMs) throws Exception {
        AuthProbeOutcome out = new AuthProbeOutcome();
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(ip, port), timeoutMs);
            sock.setSoTimeout(timeoutMs);
            OutputStream os = sock.getOutputStream();
            os.write(V380Client.buildLoginPacket(devId, (user == null || user.isEmpty()) ? "admin" : user,
                    pass == null ? "" : pass, versionByte, extended));
            os.flush();

            InputStream is = sock.getInputStream();
            byte[] resp = new byte[256];
            int total = 0;
            while (total < 24) {
                int n = is.read(resp, total, resp.length - total);
                if (n < 0) break;
                total += n;
            }
            if (total < 24) {
                out.error = CameraError.of(CameraError.Code.OFFLINE, "Respuesta V380 incompleta");
                return out;
            }
            ByteBuffer bb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
            int cmd = bb.getInt(0);
            int loginResult = bb.getInt(4);
            if (cmd != 1168) {
                out.error = CameraError.of(CameraError.Code.FIRMWARE_UNSUPPORTED, "Comando inesperado: " + cmd);
                return out;
            }
            if (loginResult == 1001) {
                out.ok = true;
                out.version = resp[12] & 0xFF;
                out.hasPtz = total >= 68 && (resp[67] & 0xFF) != 0;
                return out;
            }
            if ((loginResult == 1011 || loginResult == 1012) && !extended) {
                out.retryExtended = true;
                return out;
            }
            if (loginResult == 1011 || loginResult == 1012 || loginResult == 1018) {
                out.error = CameraError.of(CameraError.Code.AUTH_FAILED, "V380 código " + loginResult);
                return out;
            }
            out.error = CameraError.of(CameraError.Code.FIRMWARE_UNSUPPORTED, "V380 código " + loginResult);
            return out;
        }
    }

    @Override
    public StreamHandle startStream(CameraProfile profile, boolean preferMainStream, StreamSink sink) {
        V380LiveHandle handle = new V380LiveHandle(profile, preferMainStream, sink);
        handle.launch(preferMainStream);
        return handle;
    }

    private static final class V380LiveHandle implements StreamHandle {
        private final CameraProfile profile;
        private final StreamSink sink;
        private volatile V380Client client;
        private volatile CameraCapabilities capabilities;

        V380LiveHandle(CameraProfile profile, boolean preferMainStream, StreamSink sink) {
            this.profile = profile;
            this.sink = sink;
            this.capabilities = CameraCapabilities.builder()
                    .video(true).audio(true).ptz(profile.ptzEnabled)
                    .snapshots(true).recording(true).lightControl(true)
                    .qualitySelection(true).secondaryStream(true)
                    .authentication(true).secureTransport(false)
                    .build();
        }

        synchronized void launch(boolean hd) {
            if (client != null) {
                client.stop();
                client = null;
            }
            int devId = 0;
            try { devId = Integer.parseInt(profile.deviceId != null ? profile.deviceId.trim() : ""); } catch (Exception ignored) {}
            sink.onCapabilitiesUpdated(capabilities);
            sink.onState(ConnectionState.AUTHENTICATING, "Conectando V380 LAN...");
            client = new V380Client(profile.ip, profile.port, devId, profile.username, profile.password, hd,
                    new V380Client.Listener() {
                        @Override public void onStatus(String status) {
                            sink.onState(ConnectionState.NEGOTIATING, status);
                        }
                        @Override public void onReconnecting(int attempt) {
                            sink.onReconnecting(attempt);
                        }
                        @Override public void onStreamInfo(int width, int height, int fps, boolean hasPtz, String codecHint) {
                            capabilities = CameraCapabilities.builder()
                                    .video(true).audio(true).ptz(hasPtz)
                                    .snapshots(true).recording(true).lightControl(true)
                                    .qualitySelection(true).secondaryStream(true)
                                    .authentication(true).secureTransport(false)
                                    .build();
                            sink.onCapabilitiesUpdated(capabilities);
                            sink.onStreamInfo(width, height, fps, codecHint);
                        }
                        @Override public void onVideoFrame(byte[] annexBData, boolean isKeyFrame, boolean isHevc) {
                            sink.onEncodedVideo(annexBData, isKeyFrame, isHevc);
                        }
                        @Override public void onAudioFrame(byte[] adpcmPayload) {
                            sink.onAdpcmAudio(adpcmPayload);
                        }
                        @Override public void onError(String message, boolean permanent) {
                            CameraError.Code code = (message.contains("1012") || message.contains("1011") || message.contains("1018"))
                                    ? CameraError.Code.AUTH_FAILED
                                    : (message.contains("cifra el stream") || message.contains("0x9c")
                                    ? CameraError.Code.FIRMWARE_UNSUPPORTED
                                    : CameraError.Code.NETWORK_ERROR);
                            sink.onError(new CameraError(code, message, message));
                        }
                    });
            client.start();
        }

        @Override
        public boolean sendPtz(PtzCommand command) {
            V380Client c = client;
            if (c == null) return false;
            switch (command) {
                case UP:    return c.sendPtz(V380Client.PtzDirection.UP);
                case DOWN:  return c.sendPtz(V380Client.PtzDirection.DOWN);
                case LEFT:  return c.sendPtz(V380Client.PtzDirection.LEFT);
                case RIGHT: return c.sendPtz(V380Client.PtzDirection.RIGHT);
                case STOP:  return c.sendPtz(V380Client.PtzDirection.STOP);
                default:    return false;
            }
        }

        @Override
        public boolean sendLight(LightSetting setting) {
            V380Client c = client;
            if (c == null) return false;
            switch (setting) {
                case ON:   return c.sendLight(V380Client.LightMode.ON);
                case OFF:  return c.sendLight(V380Client.LightMode.OFF);
                default:   return c.sendLight(V380Client.LightMode.AUTO);
            }
        }

        @Override
        public boolean selectStream(boolean mainStream) {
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
                client.sendPtz(V380Client.PtzDirection.STOP);
                client.stop();
                client = null;
            }
        }
    }
}
