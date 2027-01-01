package com.camlibre.app.protocol;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pure-Java universal RTSP over TCP (interleaved) client.
 * Supports Basic and Digest (MD5) authentication, SDP parsing (sprop-parameter-sets),
 * H.264 (RFC 6184: Single NAL, STAP-A, FU-A) and H.265/HEVC (RFC 7798: Single, AP, FU).
 */
public class RtspClient {

    public interface Listener {
        void onStatus(String status);
        void onCodecDetected(boolean isHevc, List<byte[]> initialParamSets);
        void onVideoNal(byte[] annexBData, boolean isKeyFrame, boolean isHevc);
        void onError(String message);
    }

    private static final byte[] START_CODE = { 0x00, 0x00, 0x00, 0x01 };

    private final String rtspUrl;
    private final String username;
    private final String password;
    private final Listener listener;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Socket activeSocket;
    private Thread workerThread;

    private int cseq = 1;
    private String sessionId = null;
    private String authRealm = null;
    private String authNonce = null;
    private boolean useBasicAuth = false;

    public RtspClient(String rtspUrl, String username, String password, Listener listener) {
        this.rtspUrl = rtspUrl;
        this.username = username != null ? username : "";
        this.password = password != null ? password : "";
        this.listener = listener;
    }

    public void start() {
        if (!running.compareAndSet(false, true)) return;
        workerThread = new Thread(this::runLoop, "RtspClient-Worker");
        workerThread.start();
    }

    public void stop() {
        running.set(false);
        Socket s = activeSocket;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) {}
        }
        if (workerThread != null) {
            workerThread.interrupt();
        }
    }

    private void runLoop() {
        int attempt = 0;
        while (running.get()) {
            attempt++;
            try {
                connectAndStream();
            } catch (Exception e) {
                if (!running.get()) break;
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                listener.onError("RTSP: " + msg);
                int waitMs = Math.min(5000, 1500 * attempt);
                listener.onStatus("Reconectando RTSP en " + (waitMs / 1000) + "s...");
                try { Thread.sleep(waitMs); } catch (InterruptedException ie) { break; }
            }
        }
    }

    private void connectAndStream() throws Exception {
        URI uri = new URI(rtspUrl.trim());
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new IOException("URL RTSP inválida: " + rtspUrl);
        }
        int port = uri.getPort() > 0 ? uri.getPort() : 554;

        String effectiveUser = this.username;
        String effectivePass = this.password;
        if (uri.getUserInfo() != null && !uri.getUserInfo().isEmpty()) {
            String[] parts = uri.getUserInfo().split(":", 2);
            if (effectiveUser.isEmpty()) effectiveUser = parts[0];
            if (effectivePass.isEmpty() && parts.length > 1) effectivePass = parts[1];
        }

        // Clean URL without userinfo for RTSP requests
        String cleanUrl = "rtsp://" + host + ":" + port
                + (uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath())
                + (uri.getRawQuery() != null ? "?" + uri.getRawQuery() : "");

        cseq = 1;
        sessionId = null;
        authRealm = null;
        authNonce = null;
        useBasicAuth = false;

        listener.onStatus("Conectando RTSP a " + host + ":" + port + "...");
        try (Socket sock = new Socket()) {
            activeSocket = sock;
            sock.connect(new InetSocketAddress(host, port), 6000);
            sock.setTcpNoDelay(true);
            sock.setSoTimeout(10000);

            OutputStream out = sock.getOutputStream();
            BufferedInputStream in = new BufferedInputStream(sock.getInputStream(), 65536);

            // 1. OPTIONS
            sendRequest(out, "OPTIONS", cleanUrl, effectiveUser, effectivePass, null);
            readRtspResponse(in);

            // 2. DESCRIBE (handle 401 Digest/Basic automatically)
            Map<String, String> descExtra = new HashMap<>();
            descExtra.put("Accept", "application/sdp");
            sendRequest(out, "DESCRIBE", cleanUrl, effectiveUser, effectivePass, descExtra);
            RtspResponse desc = readRtspResponse(in);

            if (desc.statusCode == 401) {
                parseWwwAuthenticate(desc.headers.get("www-authenticate"));
                sendRequest(out, "DESCRIBE", cleanUrl, effectiveUser, effectivePass, descExtra);
                desc = readRtspResponse(in);
            }
            if (desc.statusCode != 200) {
                throw new IOException("DESCRIBE falló (HTTP/RTSP " + desc.statusCode + ")");
            }

            SdpVideoTrack track = parseSdpVideoTrack(desc.body, cleanUrl);
            if (track == null) {
                throw new IOException("No se encontró pista de video H.264/H.265 en el SDP");
            }
            listener.onCodecDetected(track.isHevc, track.paramSets);

            // 3. SETUP (TCP interleaved)
            Map<String, String> setupExtra = new HashMap<>();
            setupExtra.put("Transport", "RTP/AVP/TCP;unicast;interleaved=0-1");
            sendRequest(out, "SETUP", track.controlUrl, effectiveUser, effectivePass, setupExtra);
            RtspResponse setup = readRtspResponse(in);
            if (setup.statusCode != 200) {
                throw new IOException("SETUP falló (código " + setup.statusCode + ")");
            }
            String sessHdr = setup.headers.get("session");
            if (sessHdr != null) {
                int semi = sessHdr.indexOf(';');
                sessionId = (semi >= 0 ? sessHdr.substring(0, semi) : sessHdr).trim();
            }

            // 4. PLAY
            Map<String, String> playExtra = new HashMap<>();
            playExtra.put("Range", "npt=0.000-");
            sendRequest(out, "PLAY", cleanUrl, effectiveUser, effectivePass, playExtra);
            RtspResponse play = readRtspResponse(in);
            if (play.statusCode != 200) {
                throw new IOException("PLAY falló (código " + play.statusCode + ")");
            }

            listener.onStatus("Conectado en vivo • RTSP (" + (track.isHevc ? "H.265" : "H.264") + ")");

            // Emit SDP SPS/PPS immediately
            for (byte[] ps : track.paramSets) {
                listener.onVideoNal(wrapStartCode(ps), true, track.isHevc);
            }

            // 5. Interleaved RTP framing loop
            ByteArrayOutputStream fuBuffer = new ByteArrayOutputStream(65536);
            boolean fuActive = false;
            long lastKeepAlive = System.currentTimeMillis();

            while (running.get()) {
                long now = System.currentTimeMillis();
                if (now - lastKeepAlive > 25000) {
                    try {
                        sendRequest(out, "OPTIONS", cleanUrl, effectiveUser, effectivePass, null);
                    } catch (IOException ignored) {}
                    lastKeepAlive = now;
                }

                int b = in.read();
                if (b < 0) throw new EOFException("Stream RTSP cerrado");

                if (b == '$') {
                    int channel = in.read();
                    int lenHi = in.read();
                    int lenLo = in.read();
                    if (channel < 0 || lenHi < 0 || lenLo < 0) {
                        throw new EOFException("Cabecera RTP truncada");
                    }
                    int pktLen = ((lenHi & 0xFF) << 8) | (lenLo & 0xFF);
                    byte[] pkt = new byte[pktLen];
                    readFully(in, pkt, 0, pktLen);

                    if (channel == 0 && pktLen > 12) {
                        int csrcCount = pkt[0] & 0x0F;
                        boolean hasExt = (pkt[0] & 0x10) != 0;
                        boolean hasPad = (pkt[0] & 0x20) != 0;
                        int offset = 12 + csrcCount * 4;
                        if (hasExt && offset + 4 <= pktLen) {
                            int extWords = ((pkt[offset + 2] & 0xFF) << 8) | (pkt[offset + 3] & 0xFF);
                            offset += 4 + extWords * 4;
                        }
                        int end = pktLen;
                        if (hasPad && end > offset) {
                            int padLen = pkt[end - 1] & 0xFF;
                            end = Math.max(offset, end - padLen);
                        }
                        if (offset < end) {
                            if (track.isHevc) {
                                fuActive = handleHevcRtp(pkt, offset, end - offset, fuBuffer, fuActive);
                            } else {
                                fuActive = handleH264Rtp(pkt, offset, end - offset, fuBuffer, fuActive);
                            }
                        }
                    }
                } else if (b == 'R') {
                    // Asynchronous RTSP response to keepalive OPTIONS - drain until \r\n\r\n
                    drainRtspLineBlock(in);
                }
            }

            try {
                sendRequest(out, "TEARDOWN", cleanUrl, effectiveUser, effectivePass, null);
            } catch (Exception ignored) {}
        } finally {
            activeSocket = null;
        }
    }

    private boolean handleH264Rtp(byte[] pkt, int off, int len,
                                  ByteArrayOutputStream fuBuf, boolean fuActive) {
        int nalHeader = pkt[off] & 0xFF;
        int nalType = nalHeader & 0x1F;

        if (nalType >= 1 && nalType <= 23) {
            byte[] out = new byte[4 + len];
            System.arraycopy(START_CODE, 0, out, 0, 4);
            System.arraycopy(pkt, off, out, 4, len);
            listener.onVideoNal(out, nalType == 5 || nalType == 7 || nalType == 8, false);
            return false;
        } else if (nalType == 24) { // STAP-A
            int pos = off + 1;
            int limit = off + len;
            while (pos + 2 <= limit) {
                int naluSize = ((pkt[pos] & 0xFF) << 8) | (pkt[pos + 1] & 0xFF);
                pos += 2;
                if (naluSize <= 0 || pos + naluSize > limit) break;
                int subType = pkt[pos] & 0x1F;
                byte[] out = new byte[4 + naluSize];
                System.arraycopy(START_CODE, 0, out, 0, 4);
                System.arraycopy(pkt, pos, out, 4, naluSize);
                listener.onVideoNal(out, subType == 5 || subType == 7 || subType == 8, false);
                pos += naluSize;
            }
            return false;
        } else if (nalType == 28 && len > 2) { // FU-A
            int fuHeader = pkt[off + 1] & 0xFF;
            boolean start = (fuHeader & 0x80) != 0;
            boolean end = (fuHeader & 0x40) != 0;
            int origType = fuHeader & 0x1F;

            if (start) {
                fuBuf.reset();
                fuBuf.write(START_CODE, 0, 4);
                int reconstructedHeader = (nalHeader & 0xE0) | origType;
                fuBuf.write(reconstructedHeader);
                fuBuf.write(pkt, off + 2, len - 2);
                fuActive = true;
            } else if (fuActive) {
                fuBuf.write(pkt, off + 2, len - 2);
            }

            if (end && fuActive) {
                byte[] nal = fuBuf.toByteArray();
                fuBuf.reset();
                fuActive = false;
                listener.onVideoNal(nal, origType == 5, false);
            }
            return fuActive;
        }
        return fuActive;
    }

    private boolean handleHevcRtp(byte[] pkt, int off, int len,
                                  ByteArrayOutputStream fuBuf, boolean fuActive) {
        if (len < 2) return fuActive;
        int nalType = (pkt[off] >> 1) & 0x3F;

        if (nalType < 48) { // Single NAL unit
            byte[] out = new byte[4 + len];
            System.arraycopy(START_CODE, 0, out, 0, 4);
            System.arraycopy(pkt, off, out, 4, len);
            listener.onVideoNal(out, nalType == 19 || nalType == 20 || nalType == 32 || nalType == 33 || nalType == 34, true);
            return false;
        } else if (nalType == 48) { // Aggregation Packet (AP)
            int pos = off + 2;
            int limit = off + len;
            while (pos + 2 <= limit) {
                int naluSize = ((pkt[pos] & 0xFF) << 8) | (pkt[pos + 1] & 0xFF);
                pos += 2;
                if (naluSize <= 0 || pos + naluSize > limit) break;
                int subType = (pkt[pos] >> 1) & 0x3F;
                byte[] out = new byte[4 + naluSize];
                System.arraycopy(START_CODE, 0, out, 0, 4);
                System.arraycopy(pkt, pos, out, 4, naluSize);
                listener.onVideoNal(out, subType == 19 || subType == 20 || subType >= 32 && subType <= 34, true);
                pos += naluSize;
            }
            return false;
        } else if (nalType == 49 && len > 3) { // Fragmentation Unit (FU)
            int fuHeader = pkt[off + 2] & 0xFF;
            boolean start = (fuHeader & 0x80) != 0;
            boolean end = (fuHeader & 0x40) != 0;
            int origType = fuHeader & 0x3F;

            if (start) {
                fuBuf.reset();
                fuBuf.write(START_CODE, 0, 4);
                int b0 = (pkt[off] & 0x81) | (origType << 1);
                int b1 = pkt[off + 1] & 0xFF;
                fuBuf.write(b0);
                fuBuf.write(b1);
                fuBuf.write(pkt, off + 3, len - 3);
                fuActive = true;
            } else if (fuActive) {
                fuBuf.write(pkt, off + 3, len - 3);
            }

            if (end && fuActive) {
                byte[] nal = fuBuf.toByteArray();
                fuBuf.reset();
                fuActive = false;
                listener.onVideoNal(nal, origType == 19 || origType == 20, true);
            }
            return fuActive;
        }
        return fuActive;
    }

    private void sendRequest(OutputStream out, String method, String url,
                             String user, String pass, Map<String, String> extra) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append(method).append(' ').append(url).append(" RTSP/1.0\r\n");
        sb.append("CSeq: ").append(cseq++).append("\r\n");
        sb.append("User-Agent: CamLibre/1.0\r\n");
        if (sessionId != null) {
            sb.append("Session: ").append(sessionId).append("\r\n");
        }
        if (authRealm != null && authNonce != null) {
            sb.append("Authorization: ").append(buildDigestHeader(method, url, user, pass, authRealm, authNonce)).append("\r\n");
        } else if (useBasicAuth && !user.isEmpty()) {
            String raw = user + ":" + pass;
            String b64 = Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
            sb.append("Authorization: Basic ").append(b64).append("\r\n");
        }
        if (extra != null) {
            for (Map.Entry<String, String> e : extra.entrySet()) {
                sb.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
            }
        }
        sb.append("\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    public static String buildDigestHeader(String method, String uri, String user, String pass,
                                           String realm, String nonce) throws Exception {
        String ha1 = md5Hex(user + ":" + realm + ":" + pass);
        String ha2 = md5Hex(method + ":" + uri);
        String response = md5Hex(ha1 + ":" + nonce + ":" + ha2);
        return "Digest username=\"" + user + "\", realm=\"" + realm + "\", nonce=\"" + nonce
                + "\", uri=\"" + uri + "\", response=\"" + response + "\"";
    }

    private static String md5Hex(String s) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] digest = md.digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(32);
        for (byte b : digest) {
            sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        }
        return sb.toString();
    }

    private void parseWwwAuthenticate(String header) {
        if (header == null) return;
        if (header.toLowerCase(Locale.US).contains("digest")) {
            authRealm = extractQuoted(header, "realm");
            authNonce = extractQuoted(header, "nonce");
            useBasicAuth = false;
        } else if (header.toLowerCase(Locale.US).contains("basic")) {
            useBasicAuth = true;
        }
    }

    private static String extractQuoted(String src, String key) {
        String marker = key + "=\"";
        int idx = src.indexOf(marker);
        if (idx < 0) return null;
        int start = idx + marker.length();
        int end = src.indexOf('"', start);
        return end > start ? src.substring(start, end) : null;
    }

    public static class SdpVideoTrack {
        public String controlUrl;
        public boolean isHevc;
        public List<byte[]> paramSets = new ArrayList<>();
    }

    public static SdpVideoTrack parseSdpVideoTrack(String sdp, String baseUrl) {
        if (sdp == null) return null;
        String[] lines = sdp.split("\\r?\\n");
        boolean inVideo = false;
        SdpVideoTrack track = null;
        String control = null;

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.startsWith("m=")) {
                inVideo = line.startsWith("m=video ");
                if (inVideo && track == null) {
                    track = new SdpVideoTrack();
                }
            } else if (inVideo && track != null) {
                if (line.startsWith("a=rtpmap:")) {
                    String upper = line.toUpperCase(Locale.US);
                    if (upper.contains("H265/") || upper.contains("HEVC/")) {
                        track.isHevc = true;
                    }
                } else if (line.startsWith("a=control:")) {
                    control = line.substring("a=control:".length()).trim();
                } else if (line.startsWith("a=fmtp:")) {
                    parseFmtpParams(line, track.paramSets);
                }
            }
        }
        if (track == null) return null;

        if (control == null || control.equals("*")) {
            track.controlUrl = baseUrl;
        } else if (control.startsWith("rtsp://")) {
            track.controlUrl = control;
        } else {
            track.controlUrl = baseUrl.endsWith("/") ? (baseUrl + control) : (baseUrl + "/" + control);
        }
        return track;
    }

    private static void parseFmtpParams(String fmtp, List<byte[]> out) {
        String[] keys = { "sprop-parameter-sets=", "sprop-vps=", "sprop-sps=", "sprop-pps=" };
        for (String k : keys) {
            int idx = fmtp.indexOf(k);
            if (idx >= 0) {
                int start = idx + k.length();
                int end = fmtp.indexOf(';', start);
                String val = (end > start ? fmtp.substring(start, end) : fmtp.substring(start)).trim();
                for (String b64 : val.split(",")) {
                    try {
                        byte[] decoded = Base64.getDecoder().decode(b64.trim());
                        if (decoded.length > 0) out.add(decoded);
                    } catch (Exception ignored) {}
                }
            }
        }
    }

    private static class RtspResponse {
        int statusCode;
        Map<String, String> headers = new HashMap<>();
        String body = "";
    }

    private RtspResponse readRtspResponse(InputStream in) throws IOException {
        String statusLine = readLine(in);
        if (statusLine == null) throw new EOFException("Sin respuesta RTSP");
        while (statusLine.isEmpty()) {
            statusLine = readLine(in);
            if (statusLine == null) throw new EOFException("Sin respuesta RTSP");
        }
        RtspResponse resp = new RtspResponse();
        String[] parts = statusLine.split(" ");
        if (parts.length >= 2) {
            try { resp.statusCode = Integer.parseInt(parts[1]); } catch (NumberFormatException ignored) {}
        }
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                String k = line.substring(0, colon).trim().toLowerCase(Locale.US);
                String v = line.substring(colon + 1).trim();
                resp.headers.put(k, v);
            }
        }
        String cl = resp.headers.get("content-length");
        if (cl != null) {
            int len = Integer.parseInt(cl.trim());
            if (len > 0 && len < 262144) {
                byte[] bodyBytes = new byte[len];
                readFully(in, bodyBytes, 0, len);
                resp.body = new String(bodyBytes, StandardCharsets.UTF_8);
            }
        }
        return resp;
    }

    private static void drainRtspLineBlock(InputStream in) throws IOException {
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            // drain headers
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') baos.write(c);
        }
        if (c < 0 && baos.size() == 0) return null;
        return baos.toString("UTF-8");
    }

    private static void readFully(InputStream in, byte[] buf, int off, int len) throws IOException {
        int r = 0;
        while (r < len) {
            int n = in.read(buf, off + r, len - r);
            if (n < 0) throw new EOFException("Fin inesperado de RTSP");
            r += n;
        }
    }

    private static byte[] wrapStartCode(byte[] rawNal) {
        byte[] out = new byte[4 + rawNal.length];
        System.arraycopy(START_CODE, 0, out, 0, 4);
        System.arraycopy(rawNal, 0, out, 4, rawNal.length);
        return out;
    }
}
