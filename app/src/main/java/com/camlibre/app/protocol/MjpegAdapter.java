package com.camlibre.app.protocol;

import android.graphics.Bitmap;

import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.engine.ConnectionState;
import com.camlibre.app.engine.ProbeResult;
import com.camlibre.app.engine.ProtocolAdapter;
import com.camlibre.app.model.CameraProfile;

import java.util.Locale;

/**
 * ProtocolAdapter integrating HTTP/HTTPS MJPEG and JPEG Snapshot cameras into Universal Camera Engine.
 */
public class MjpegAdapter implements ProtocolAdapter {

    @Override
    public CameraProtocol getProtocol() {
        return CameraProtocol.MJPEG;
    }

    @Override
    public ProbeResult probe(CameraProfile profile, int timeoutMs) {
        String url = profile.streamUrl != null ? profile.streamUrl.trim() : "";
        if (url.isEmpty()) {
            return ProbeResult.fail(CameraProtocol.MJPEG, CameraError.of(CameraError.Code.NOT_FOUND, "URL HTTP/MJPEG vacía"));
        }
        MjpegClient c = new MjpegClient(url, profile.username, profile.password, NOOP_LISTENER);
        return c.probe(timeoutMs);
    }

    @Override
    public StreamHandle startStream(CameraProfile profile, boolean preferMainStream, StreamSink sink) {
        String url = profile.streamUrl != null ? profile.streamUrl.trim() : "";
        boolean secure = url.toLowerCase(Locale.US).startsWith("https://");
        final CameraCapabilities caps = CameraCapabilities.builder()
                .video(true)
                .snapshots(true)
                .recording(false)
                .authentication(true)
                .secureTransport(secure)
                .build();

        sink.onCapabilitiesUpdated(caps);
        sink.onState(ConnectionState.CONNECTING, "Conectando HTTP/MJPEG...");

        MjpegClient client = new MjpegClient(url, profile.username, profile.password, new MjpegClient.Listener() {
            @Override public void onStatus(String status) { sink.onState(ConnectionState.BUFFERING, status); }
            @Override public void onReconnecting(int attempt) { sink.onReconnecting(attempt); }
            @Override public void onFrame(Bitmap bitmap, int width, int height) { sink.onDecodedBitmap(bitmap, width, height); }
            @Override public void onStats(int fps, int kbps) { sink.onMjpegStats(fps, kbps); }
            @Override public void onError(String message, boolean permanent) {
                CameraError.Code code = message.contains("401") || message.contains("403")
                        ? CameraError.Code.AUTH_FAILED
                        : (message.contains("certificado") ? CameraError.Code.CERTIFICATE_ERROR
                        : (message.contains("Redirección HTTP bloqueada") ? CameraError.Code.UNAUTHORIZED_ENDPOINT
                        : CameraError.Code.NETWORK_ERROR));
                sink.onError(new CameraError(code, message, message));
            }
        });
        client.start();

        return new StreamHandle() {
            @Override public void stop() { client.stop(); }
            @Override public CameraCapabilities getCapabilities() { return caps; }
        };
    }

    private static final MjpegClient.Listener NOOP_LISTENER = new MjpegClient.Listener() {
        @Override public void onStatus(String s) {}
        @Override public void onReconnecting(int a) {}
        @Override public void onFrame(Bitmap b, int w, int h) {}
        @Override public void onStats(int fps, int kbps) {}
        @Override public void onError(String m, boolean p) {}
    };
}
