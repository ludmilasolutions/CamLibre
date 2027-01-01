package com.camlibre.app.protocol;

import com.camlibre.app.security.UrlSanitizer;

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
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pure-Java universal RTSP over TCP (interleaved) client.
 *
 * Hardened in v1.0.1:
 * - Basic and Digest (MD5, RFC 2069 + RFC 2617 qop=auth) authentication.
 * - Stops immediately on permanent 401/403/404 errors (no infinite auth lockouts).
 * - Strict caps on line lengths, headers, SDP size, RTP packet size, and FU frame buffers.
 * - RTP sequence number continuity check for H.264 FU-A and H.265 FU fragmentation.
 * - Duplicate-worker prevention and credential sanitization on all error/status paths.
 */
public class RtspClient {

    public interface Listener {
        void onStatus(String status);
        void onReconnecting(int attempt);
        void onCodecDetected(boolean isHevc, List<byte[]> initialParamSets);
        void onVideoNal(byte[] annexBData, boolean isKeyFrame, boolean isHevc);
        void onError(String message, boolean permanent);
    }

    public static final int MAX_LINE_BYTES = 8 * 1024;
    public static final int MAX_HEADERS = 64;
    public static final int MAX_SDP_BYTES = 128 * 1024;
    public static final int MAX_FU_FRAME_BYTES = 4 * 1024 * 1024;
    public static final int MAX_CONSECUTIVE_RETRIES = 8;

    private static final byte[] START_CODE = { 0x00, 0x00, 0x00, 0x01 };
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String rtspUrl;
    private final String username;
    private final String password;
    private final Listener listener;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Socket activeSocket;
    private Thread workerThread;

    private int cseq = 1;
    private String sessionId = null;
    private int sessionTimeoutSec = 60;
    private String authRealm = null;
    private String authNonce = null;
    private String authQop = null;
    private String authOpaque = null;
    private int nonceCount = 0;
    private boolean useBasicAuth = false;

    public RtspClient(String rtspUrl, String username, String password, Listener listener) {
        UrlSanitizer.ParsedUrl parsed = UrlSanitizer.extractAndStripCredentials(rtspUrl);
        this.rtspUrl = parsed.cleanUrl;
        String u = (username != null && !username.isEmpty()) ? username : parsed.username;
        String p = (password != null && !password.isEmpty()) ? password : parsed.password;
        this.username = u != null ? u : "";
        this.password = p != null ? p : "";
        this.listener = listener;
    }

    public synchronized void start() {
        if (!running.compareAndSet(false, true)) return;
        workerThread = new Thread(this::runLoop, "RtspClient-Worker");
        workerThread.start();
    }

    public synchronized void stop() {
        running.set(false);
        Socket s = activeSocket;
        activeSocket = null;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) {}
        }
        if (workerThread != null) {
            workerThread.interrupt();
            workerThread = null;
        }
    }

    private static class PermanentRtspException extends IOException {
        PermanentRtspException(String message) { super(message); }
    }

    private void runLoop() {
        int attempt = 0;
        while (running.get()) {
            try {
                if (attempt > 0) {
                    listener.onReconnecting(attempt);
                }
                connectAndStream();
                attempt = 0;
            } catch (PermanentRtspException pe) {
                if (!running.get()) break;
                listener.onError(sanitize("RTSP: " + pe.getMessage()), true);
                break;
            } catch (Exception e) {
                if (!running.get()) break;
                attempt++;
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                if (attempt > MAX_CONSECUTIVE_RETRIES) {
                    listener.onError(sanitize("RTSP: " + msg + " (límite de reintentos alcanzado)"), true);
                    break;
                }
                listener.onError(sanitize("RTSP: " + msg), false);
                int waitMs = Math.min(15000, 1500 * attempt);
                listener.onStatus("Reconectando RTSP en " + (waitMs / 1000) + "s (intento " + attempt + "/" + MAX_CONSECUTIVE_RETRIES + ")...");
                try { Thread.sleep(waitMs); } catch (InterruptedException ie) { break; }
            }
        }
        running.set(false);
    }

    private void connectAndStream() throws Exception {
        URI uri;
        try {
            uri = new URI(rtspUrl.trim());
        } catch (Exception e) {
            throw new PermanentRtspException("URL RTSP inválida");
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new PermanentRtspException("URL RTSP sin host válido");
        }
        int port = uri.getPort() > 0 ? uri.getPort() : 554;
        if (port < 1 || port > 65535) {
            throw new PermanentRtspException("Puerto RTSP fuera de rango");
        }

        String cleanUrl = "rtsp://" + host + ":" + port
                + (uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath())
                + (uri.getRawQuery() != null ? "?" + uri.getRawQuery() : "");

        cseq = 1;
        sessionId = null;
        sessionTimeoutSec = 60;
        authRealm = null;
        authNonce = null;
        authQop = null;
        authOpaque = null;
        nonceCount = 0;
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
            sendRequest(out, "OPTIONS", cleanUrl, null);
            RtspResponse opt = readRtspResponse(in);
            if (opt.statusCode == 401) {
                parseWwwAuthenticate(opt.headers.get("www-authenticate"));
            }

            // 2. DESCRIBE (at most one 401 auth challenge retry)
            Map<String, String> descExtra = new HashMap<>();
            descExtra.put("Accept", "application/sdp");
            sendRequest(out, "DESCRIBE", cleanUrl, descExtra);
            RtspResponse desc = readRtspResponse(in);

            if (desc.statusCode == 401) {
                String challenge = desc.headers.get("www-authenticate");
                if (challenge == null || challenge.isEmpty()) {
                    throw new PermanentRtspException("Autenticación requerida (401) sin cabecera WWW-Authenticate");
                }
                if (username.isEmpty() && password.isEmpty()) {
                    throw new PermanentRtspException("La cámara requiere usuario y contraseña (401 Unauthorized)");
                }
                parseWwwAuthenticate(challenge);
                sendRequest(out, "DESCRIBE", cleanUrl, descExtra);
                desc = readRtspResponse(in);
            }

            if (desc.statusCode == 401 || desc.statusCode == 403) {
                throw new PermanentRtspException("Credenciales RTSP rechazadas (código " + desc.statusCode + "). Verificá usuario y contraseña.");
            }
            if (desc.statusCode == 404) {
                throw new PermanentRtspException("Ruta RTSP no encontrada en la cámara (404 Not Found). Verificá la ruta del stream.");
            }
            if (desc.statusCode != 200) {
                throw new IOException("DESCRIBE falló (código " + desc.statusCode + ")");
            }

            String contentBase = desc.headers.get("content-base");
            String baseForTrack = (contentBase != null && contentBase.startsWith("rtsp://")) ? contentBase : cleanUrl;
            SdpVideoTrack track = parseSdpVideoTrack(desc.body, baseForTrack);
            if (track == null) {
                throw new PermanentRtspException("No se encontró pista de video H.264/H.265 compatible en el SDP");
            }
            listener.onCodecDetected(track.isHevc, track.paramSets);

            // 3. SETUP (TCP interleaved)
            Map<String, String> setupExtra = new HashMap<>();
            setupExtra.put("Transport", "RTP/AVP/TCP;unicast;interleaved=0-1");
            sendRequest(out, "SETUP", track.controlUrl, setupExtra);
            RtspResponse setup = readRtspResponse(in);
            if (setup.statusCode == 401 || setup.statusCode == 403) {
                throw new PermanentRtspException("SETUP rechazado por autenticación (código " + setup.statusCode + ")");
            }
            if (setup.statusCode != 200) {
                throw new IOException("SETUP falló (código " + setup.statusCode + ")");
            }
            parseSessionHeader(setup.headers.get("session"));

            // 4. PLAY
            Map<String, String> playExtra = new HashMap<>();
            playExtra.put("Range", "npt=0.000-");
            sendRequest(out, "PLAY", cleanUrl, playExtra);
            RtspResponse play = readRtspResponse(in);
            if (play.statusCode == 454) {
                throw new IOException("Sesión RTSP caducada (454)");
            }
            if (play.statusCode != 200) {
                throw new IOException("PLAY falló (código " + play.statusCode + ")");
            }

            listener.onStatus("Conectado en vivo • RTSP (" + (track.isHevc ? "H.265" : "H.264") + ")");

            // Emit SDP parameter sets immediately
            for (byte[] ps : track.paramSets) {
                listener.onVideoNal(wrapStartCode(ps), true, track.isHevc);
            }

            // 5. Interleaved RTP framing loop with sequence-checked depacketizer
            RtpDepacketizer depacketizer = new RtpDepacketizer(track.isHevc, listener);
            long keepAliveIntervalMs = Math.max(10000L, (sessionTimeoutSec * 1000L) / 2L);
            long lastKeepAlive = System.currentTimeMillis();

            while (running.get()) {
                long now = System.currentTimeMillis();
                if (now - lastKeepAlive >= keepAliveIntervalMs) {
                    try {
                        sendRequest(out, "OPTIONS", cleanUrl, null);
                    } catch (IOException ignored) {}
                    lastKeepAlive = now;
                }

                int b = in.read();
                if (b < 0) throw new EOFException("Stream RTSP cerrado por la cámara");

                if (b == '$') {
                    int channel = in.read();
                    int lenHi = in.read();
                    int lenLo = in.read();
                    if (channel < 0 || lenHi < 0 || lenLo < 0) {
                        throw new EOFException("Cabecera RTP interleaved truncada");
                    }
                    int pktLen = ((lenHi & 0xFF) << 8) | (lenLo & 0xFF);
                    if (pktLen == 0) continue;
                    byte[] pkt = new byte[pktLen];
                    readFully(in, pkt, 0, pktLen);

                    if (channel == 0) {
                        depacketizer.feedRtpPacket(pkt, pktLen);
                    }
                } else if (b == 'R') {
                    // Asynchronous keepalive RTSP response: read & check for 454 Session Not Found
                    RtspResponse asyncResp = readRtspResponseWithFirstByte(in, b);
                    if (asyncResp.statusCode == 454) {
                        throw new IOException("Sesión RTSP expiró (454); reconectando");
                    }
                }
            }

            try {
                sendRequest(out, "TEARDOWN", cleanUrl, null);
            } catch (Exception ignored) {}
        } finally {
            activeSocket = null;
        }
    }

    /**
     * Stateful RFC 6184 (H.264) & RFC 7798 (H.265) RTP depacketizer with
     * sequence-number continuity verification and bounded FU reassembly buffers.
     */
    public static class RtpDepacketizer {
        private final boolean isHevc;
        private final Listener listener;
        private final ByteArrayOutputStream fuBuffer = new ByteArrayOutputStream(65536);
        private boolean fuActive = false;
        private int lastSeq = -1;
        private int droppedCorruptFragments = 0;

        public RtpDepacketizer(boolean isHevc, Listener listener) {
            this.isHevc = isHevc;
            this.listener = listener;
        }

        public int getDroppedCorruptFragments() {
            return droppedCorruptFragments;
        }

        public void feedRtpPacket(byte[] pkt, int pktLen) {
            if (pkt == null || pktLen <= 12) return;
            int version = (pkt[0] >> 6) & 0x03;
            if (version != 2) return;

            int seq = ((pkt[2] & 0xFF) << 8) | (pkt[3] & 0xFF);
            boolean seqDiscontinuity = (lastSeq >= 0) && (((lastSeq + 1) & 0xFFFF) != seq);
            lastSeq = seq;

            if (seqDiscontinuity && fuActive) {
                fuBuffer.reset();
                fuActive = false;
                droppedCorruptFragments++;
            }

            int csrcCount = pkt[0] & 0x0F;
            boolean hasExt = (pkt[0] & 0x10) != 0;
            boolean hasPad = (pkt[0] & 0x20) != 0;
            int offset = 12 + csrcCount * 4;
            if (offset >= pktLen) return;

            if (hasExt) {
                if (offset + 4 > pktLen) return;
                int extWords = ((pkt[offset + 2] & 0xFF) << 8) | (pkt[offset + 3] & 0xFF);
                offset += 4 + extWords * 4;
            }
            int end = pktLen;
            if (hasPad) {
                int padLen = pkt[end - 1] & 0xFF;
                if (padLen == 0 || end - padLen < offset) return;
                end -= padLen;
            }
            if (offset >= end) return;

            int payloadLen = end - offset;
            if (isHevc) {
                handleHevcRtp(pkt, offset, payloadLen);
            } else {
                handleH264Rtp(pkt, offset, payloadLen);
            }
        }

        private void handleH264Rtp(byte[] pkt, int off, int len) {
            int nalHeader = pkt[off] & 0xFF;
            int nalType = nalHeader & 0x1F;

            if (nalType >= 1 && nalType <= 23) {
                fuActive = false;
                fuBuffer.reset();
                byte[] out = new byte[4 + len];
                System.arraycopy(START_CODE, 0, out, 0, 4);
                System.arraycopy(pkt, off, out, 4, len);
                listener.onVideoNal(out, nalType == 5 || nalType == 7 || nalType == 8, false);
            } else if (nalType == 24) { // STAP-A
                fuActive = false;
                fuBuffer.reset();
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
            } else if (nalType == 28 && len > 2) { // FU-A
                int fuHeader = pkt[off + 1] & 0xFF;
                boolean start = (fuHeader & 0x80) != 0;
                boolean end = (fuHeader & 0x40) != 0;
                int origType = fuHeader & 0x1F;

                if (start) {
                    fuBuffer.reset();
                    fuBuffer.write(START_CODE, 0, 4);
                    int reconstructedHeader = (nalHeader & 0xE0) | origType;
                    fuBuffer.write(reconstructedHeader);
                    fuBuffer.write(pkt, off + 2, len - 2);
                    fuActive = true;
                } else if (fuActive) {
                    if (fuBuffer.size() + (len - 2) > MAX_FU_FRAME_BYTES) {
                        fuBuffer.reset();
                        fuActive = false;
                        droppedCorruptFragments++;
                        return;
                    }
                    fuBuffer.write(pkt, off + 2, len - 2);
                }

                if (end && fuActive) {
                    byte[] nal = fuBuffer.toByteArray();
                    fuBuffer.reset();
                    fuActive = false;
                    listener.onVideoNal(nal, origType == 5, false);
                }
            }
        }

        private void handleHevcRtp(byte[] pkt, int off, int len) {
            if (len < 2) return;
            int nalType = (pkt[off] >> 1) & 0x3F;

            if (nalType < 48) {
                fuActive = false;
                fuBuffer.reset();
                byte[] out = new byte[4 + len];
                System.arraycopy(START_CODE, 0, out, 0, 4);
                System.arraycopy(pkt, off, out, 4, len);
                listener.onVideoNal(out, nalType == 19 || nalType == 20 || (nalType >= 32 && nalType <= 34), true);
            } else if (nalType == 48) { // AP
                fuActive = false;
                fuBuffer.reset();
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
                    listener.onVideoNal(out, subType == 19 || subType == 20 || (subType >= 32 && subType <= 34), true);
                    pos += naluSize;
                }
            } else if (nalType == 49 && len > 3) { // FU
                int fuHeader = pkt[off + 2] & 0xFF;
                boolean start = (fuHeader & 0x80) != 0;
                boolean end = (fuHeader & 0x40) != 0;
                int origType = fuHeader & 0x3F;

                if (start) {
                    fuBuffer.reset();
                    fuBuffer.write(START_CODE, 0, 4);
                    int b0 = (pkt[off] & 0x81) | (origType << 1);
                    int b1 = pkt[off + 1] & 0xFF;
                    fuBuffer.write(b0);
                    fuBuffer.write(b1);
                    fuBuffer.write(pkt, off + 3, len - 3);
                    fuActive = true;
                } else if (fuActive) {
                    if (fuBuffer.size() + (len - 3) > MAX_FU_FRAME_BYTES) {
                        fuBuffer.reset();
                        fuActive = false;
                        droppedCorruptFragments++;
                        return;
                    }
                    fuBuffer.write(pkt, off + 3, len - 3);
                }

                if (end && fuActive) {
                    byte[] nal = fuBuffer.toByteArray();
                    fuBuffer.reset();
                    fuActive = false;
                    listener.onVideoNal(nal, origType == 19 || origType == 20, true);
                }
            }
        }
    }

    private void sendRequest(OutputStream out, String method, String url, Map<String, String> extra) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append(method).append(' ').append(url).append(" RTSP/1.0\r\n");
        sb.append("CSeq: ").append(cseq++).append("\r\n");
        sb.append("User-Agent: CamLibre/1.0.1\r\n");
        if (sessionId != null) {
            sb.append("Session: ").append(sessionId).append("\r\n");
        }
        if (authRealm != null && authNonce != null) {
            nonceCount++;
            sb.append("Authorization: ")
                    .append(buildDigestHeader(method, url, username, password, authRealm, authNonce, authQop, authOpaque, nonceCount))
                    .append("\r\n");
        } else if (useBasicAuth && !username.isEmpty()) {
            String raw = username + ":" + password;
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
        return buildDigestHeader(method, uri, user, pass, realm, nonce, null, null, 1);
    }

    public static String buildDigestHeader(String method, String uri, String user, String pass,
                                           String realm, String nonce, String qop, String opaque, int nc) throws Exception {
        String ha1 = md5Hex(user + ":" + realm + ":" + pass);
        String ha2 = md5Hex(method + ":" + uri);
        StringBuilder sb = new StringBuilder();
        sb.append("Digest username=\"").append(user)
                .append("\", realm=\"").append(realm)
                .append("\", nonce=\"").append(nonce)
                .append("\", uri=\"").append(uri).append("\"");

        if (qop != null && qop.toLowerCase(Locale.US).contains("auth")) {
            String ncHex = String.format(Locale.US, "%08x", Math.max(1, nc));
            byte[] cnonceBytes = new byte[8];
            RANDOM.nextBytes(cnonceBytes);
            StringBuilder cn = new StringBuilder(16);
            for (byte b : cnonceBytes) cn.append(String.format(Locale.US, "%02x", b & 0xFF));
            String cnonce = cn.toString();
            String response = md5Hex(ha1 + ":" + nonce + ":" + ncHex + ":" + cnonce + ":auth:" + ha2);
            sb.append(", qop=auth, nc=").append(ncHex)
                    .append(", cnonce=\"").append(cnonce)
                    .append("\", response=\"").append(response).append("\"");
        } else {
            String response = md5Hex(ha1 + ":" + nonce + ":" + ha2);
            sb.append(", response=\"").append(response).append("\"");
        }
        if (opaque != null && !opaque.isEmpty()) {
            sb.append(", opaque=\"").append(opaque).append("\"");
        }
        return sb.toString();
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
            authQop = extractQuoted(header, "qop");
            authOpaque = extractQuoted(header, "opaque");
            nonceCount = 0;
            useBasicAuth = false;
        } else if (header.toLowerCase(Locale.US).contains("basic")) {
            authRealm = null;
            authNonce = null;
            useBasicAuth = true;
        }
    }

    private void parseSessionHeader(String sessHdr) {
        if (sessHdr == null || sessHdr.isEmpty()) return;
        String[] parts = sessHdr.split(";");
        sessionId = parts[0].trim();
        for (int i = 1; i < parts.length; i++) {
            String p = parts[i].trim().toLowerCase(Locale.US);
            if (p.startsWith("timeout=")) {
                try {
                    int t = Integer.parseInt(p.substring("timeout=".length()).trim());
                    if (t >= 10 && t <= 600) sessionTimeoutSec = t;
                } catch (NumberFormatException ignored) {}
            }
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
        if (sdp == null || sdp.isEmpty()) return null;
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
                        if (decoded.length > 0 && decoded.length <= 4096) out.add(decoded);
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
        String statusLine = readLineBounded(in);
        if (statusLine == null) throw new EOFException("Sin respuesta RTSP");
        int blankGuard = 0;
        while (statusLine.isEmpty()) {
            if (++blankGuard > 16) throw new IOException("Demasiadas líneas vacías en respuesta RTSP");
            statusLine = readLineBounded(in);
            if (statusLine == null) throw new EOFException("Sin respuesta RTSP");
        }
        return parseResponseAfterStatusLine(in, statusLine);
    }

    private RtspResponse readRtspResponseWithFirstByte(InputStream in, int firstByte) throws IOException {
        String rest = readLineBounded(in);
        if (rest == null) throw new EOFException("Respuesta RTSP truncada");
        return parseResponseAfterStatusLine(in, ((char) firstByte) + rest);
    }

    private RtspResponse parseResponseAfterStatusLine(InputStream in, String statusLine) throws IOException {
        RtspResponse resp = new RtspResponse();
        String[] parts = statusLine.split(" ");
        if (parts.length >= 2) {
            try { resp.statusCode = Integer.parseInt(parts[1]); } catch (NumberFormatException ignored) {}
        }
        String line;
        int hdrCount = 0;
        while ((line = readLineBounded(in)) != null && !line.isEmpty()) {
            if (++hdrCount > MAX_HEADERS) {
                throw new IOException("Demasiadas cabeceras RTSP (> " + MAX_HEADERS + ")");
            }
            int colon = line.indexOf(':');
            if (colon > 0) {
                String k = line.substring(0, colon).trim().toLowerCase(Locale.US);
                String v = line.substring(colon + 1).trim();
                resp.headers.put(k, v);
            }
        }
        String cl = resp.headers.get("content-length");
        if (cl != null) {
            int len;
            try {
                len = Integer.parseInt(cl.trim());
            } catch (NumberFormatException e) {
                throw new IOException("Content-Length RTSP inválido");
            }
            if (len < 0 || len > MAX_SDP_BYTES) {
                throw new IOException("Cuerpo SDP/RTSP fuera de límite (" + len + " bytes)");
            }
            if (len > 0) {
                byte[] bodyBytes = new byte[len];
                readFully(in, bodyBytes, 0, len);
                resp.body = new String(bodyBytes, StandardCharsets.UTF_8);
            }
        }
        return resp;
    }

    private static String readLineBounded(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') {
                if (baos.size() >= MAX_LINE_BYTES) {
                    throw new IOException("Línea RTSP excede el límite permitido");
                }
                baos.write(c);
            }
        }
        if (c < 0 && baos.size() == 0) return null;
        return baos.toString("UTF-8");
    }

    private static void readFully(InputStream in, byte[] buf, int off, int len) throws IOException {
        int r = 0;
        while (r < len) {
            int n = in.read(buf, off + r, len - r);
            if (n < 0) throw new EOFException("Fin inesperado de stream RTSP");
            r += n;
        }
    }

    private static byte[] wrapStartCode(byte[] rawNal) {
        byte[] out = new byte[4 + rawNal.length];
        System.arraycopy(START_CODE, 0, out, 0, 4);
        System.arraycopy(rawNal, 0, out, 4, rawNal.length);
        return out;
    }

    private String sanitize(String msg) {
        return UrlSanitizer.sanitizeText(msg, password);
    }
}
