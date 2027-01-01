package com.camlibre.app.protocol;

import com.camlibre.app.security.UrlSanitizer;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Native LAN TCP client for Macrovideo / V380 / V380 Pro IP cameras (port 8800).
 *
 * Hardened in v1.0.1:
 * - Strict bounds on frame reassembly buffers (4 MB video, 256 KB audio) and command queue (32).
 * - Respects permanent authentication rejections (1011, 1012, 1018) without aggressive retries.
 * - Bounded exponential backoff (max 8 attempts, capped at 15s).
 * - Deterministic socket shutdown and sanitized error messages.
 * - Does not attempt to bypass firmware encryption or device authentication.
 */
public class V380Client {

    public enum PtzDirection { UP, DOWN, LEFT, RIGHT, STOP }
    public enum LightMode { OFF, ON, AUTO }

    public interface Listener {
        void onStatus(String status);
        void onReconnecting(int attempt);
        void onStreamInfo(int width, int height, int fps, boolean hasPtz, String codecHint);
        void onVideoFrame(byte[] annexBData, boolean isKeyFrame, boolean isHevc);
        void onAudioFrame(byte[] adpcmPayload);
        void onError(String message, boolean permanent);
    }

    public static final int MAX_VIDEO_FRAME_BYTES = 4 * 1024 * 1024;
    public static final int MAX_AUDIO_FRAME_BYTES = 256 * 1024;
    public static final int MAX_CHUNK_BYTES = 4096;
    public static final int MAX_CONSECUTIVE_RETRIES = 8;

    private static final byte[] PTZ_RIGHT = { (byte)0xaa, 0x00, 0x00, 0x00, (byte)0xe8, 0x03, (byte)0xe8, 0x03, (byte)0xe9, 0x03, (byte)0xe8, 0x03, 0x00, 0x00, 0x01, 0x00 };
    private static final byte[] PTZ_LEFT  = { (byte)0xaa, 0x00, 0x00, 0x00, (byte)0xe8, 0x03, (byte)0xe8, 0x03, (byte)0xea, 0x03, (byte)0xe8, 0x03, 0x00, 0x00, 0x01, 0x00 };
    private static final byte[] PTZ_UP    = { (byte)0xaa, 0x00, 0x00, 0x00, (byte)0xe8, 0x03, (byte)0xe8, 0x03, (byte)0xe8, 0x03, (byte)0xeb, 0x03, 0x00, 0x00, 0x01, 0x00 };
    private static final byte[] PTZ_DOWN  = { (byte)0xaa, 0x00, 0x00, 0x00, (byte)0xe8, 0x03, (byte)0xe8, 0x03, (byte)0xe8, 0x03, (byte)0xec, 0x03, 0x00, 0x00, 0x01, 0x00 };
    private static final byte[] PTZ_STOP  = { (byte)0xaa, 0x00, 0x00, 0x00, (byte)0xe8, 0x03, (byte)0xe8, 0x03, (byte)0xe8, 0x03, (byte)0xe8, 0x03, 0x00, 0x00, 0x01, 0x00 };

    private static final byte[] LIGHT_ON   = { (byte)0xc4, 0x00, 0x00, 0x00, (byte)0xe9, 0x03, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00 };
    private static final byte[] LIGHT_OFF  = { (byte)0xc4, 0x00, 0x00, 0x00, (byte)0xea, 0x03, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00 };
    private static final byte[] LIGHT_AUTO = { (byte)0xc4, 0x00, 0x00, 0x00, (byte)0xeb, 0x03, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00 };

    private final String ip;
    private final int port;
    private final int deviceId;
    private final String username;
    private final String password;
    private final boolean hdQuality;
    private final Listener listener;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ArrayBlockingQueue<byte[]> commandQueue = new ArrayBlockingQueue<>(32);
    private volatile Socket activeAuthSocket;
    private volatile Socket activeStreamSocket;
    private Thread workerThread;

    public V380Client(String ip, int port, int deviceId, String username, String password,
                      boolean hdQuality, Listener listener) {
        this.ip = ip != null ? ip.trim() : "";
        this.port = (port > 0 && port <= 65535) ? port : 8800;
        this.deviceId = deviceId;
        this.username = (username == null || username.isEmpty()) ? "admin" : username;
        this.password = password == null ? "" : password;
        this.hdQuality = hdQuality;
        this.listener = listener;
    }

    public synchronized void start() {
        if (!running.compareAndSet(false, true)) return;
        commandQueue.clear();
        workerThread = new Thread(this::runLoop, "V380Client-Worker");
        workerThread.start();
    }

    public synchronized void stop() {
        running.set(false);
        commandQueue.clear();
        closeQuietly(activeAuthSocket);
        closeQuietly(activeStreamSocket);
        activeAuthSocket = null;
        activeStreamSocket = null;
        if (workerThread != null) {
            workerThread.interrupt();
            workerThread = null;
        }
    }

    public boolean sendPtz(PtzDirection dir) {
        if (!running.get() || dir == null) return false;
        byte[] pkt;
        switch (dir) {
            case UP:    pkt = PTZ_UP; break;
            case DOWN:  pkt = PTZ_DOWN; break;
            case LEFT:  pkt = PTZ_LEFT; break;
            case RIGHT: pkt = PTZ_RIGHT; break;
            default:    pkt = PTZ_STOP; break;
        }
        return enqueueCommand(pkt);
    }

    public boolean sendLight(LightMode mode) {
        if (!running.get() || mode == null) return false;
        byte[] pkt;
        switch (mode) {
            case ON:   pkt = LIGHT_ON; break;
            case OFF:  pkt = LIGHT_OFF; break;
            default:   pkt = LIGHT_AUTO; break;
        }
        return enqueueCommand(pkt);
    }

    private boolean enqueueCommand(byte[] pkt) {
        if (!commandQueue.offer(pkt)) {
            commandQueue.poll(); // drop oldest queued control command
            return commandQueue.offer(pkt);
        }
        return true;
    }

    private static class PermanentV380Exception extends IOException {
        PermanentV380Exception(String msg) { super(msg); }
    }

    private static class AuthProbeRetryException extends Exception {
        AuthProbeRetryException(String msg) { super(msg); }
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
            } catch (PermanentV380Exception pe) {
                if (!running.get()) break;
                listener.onError(sanitize("V380 (" + ip + ":" + port + "): " + pe.getMessage()), true);
                break;
            } catch (Exception e) {
                if (!running.get()) break;
                attempt++;
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                if (attempt > MAX_CONSECUTIVE_RETRIES) {
                    listener.onError(sanitize("V380 (" + ip + ":" + port + "): " + msg + " (límite de reintentos alcanzado)"), true);
                    break;
                }
                listener.onError(sanitize("V380 (" + ip + ":" + port + "): " + msg), false);
                int waitMs = Math.min(15000, 1500 * attempt);
                listener.onStatus("Reintentando conexión en " + (waitMs / 1000) + "s (intento " + attempt + "/" + MAX_CONSECUTIVE_RETRIES + ")...");
                try { Thread.sleep(waitMs); } catch (InterruptedException ie) { break; }
            }
        }
        running.set(false);
    }

    private static class AuthResult {
        int authTicket;
        int session;
        int version;
        boolean hasPtz;
    }

    private AuthResult authenticate() throws Exception {
        if (ip.isEmpty() || deviceId <= 0) {
            throw new PermanentV380Exception("IP o Device ID inválido");
        }
        listener.onStatus("Autenticando en " + ip + ":" + port + "...");
        try {
            return tryAuth(2, this.username, false);
        } catch (AuthProbeRetryException retry1) {
            if (!running.get()) throw new IOException("Cancelado");
            listener.onStatus("Probando protocolo V380 Pro (v31)...");
            try {
                return tryAuth(31, this.username, true);
            } catch (AuthProbeRetryException retry2) {
                if (!running.get()) throw new IOException("Cancelado");
                String idUser = String.valueOf(deviceId);
                if (!idUser.equals(this.username)) {
                    listener.onStatus("Probando autenticación con ID de dispositivo...");
                    try {
                        return tryAuth(31, idUser, true);
                    } catch (AuthProbeRetryException retry3) {
                        throw new PermanentV380Exception(retry3.getMessage());
                    }
                }
                throw new PermanentV380Exception(retry2.getMessage());
            }
        }
    }

    private AuthResult tryAuth(int versionByte, String user, boolean extended) throws Exception {
        try (Socket sock = new Socket()) {
            activeAuthSocket = sock;
            sock.connect(new InetSocketAddress(ip, port), 5000);
            sock.setSoTimeout(6000);

            byte[] req = buildLoginPacket(deviceId, user, password, versionByte, extended);
            OutputStream out = sock.getOutputStream();
            out.write(req);
            out.flush();

            InputStream in = sock.getInputStream();
            byte[] resp = new byte[256];
            int read = readAtLeast(in, resp, 24);
            if (read < 24) {
                throw new IOException("Respuesta de autenticación incompleta (" + read + " bytes)");
            }

            ByteBuffer bb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
            int cmd = bb.getInt(0);
            int loginResult = bb.getInt(4);
            int resultValue = bb.getInt(8);
            int version = resp[12] & 0xFF;
            int authTicket = bb.getInt(13);
            int session = bb.getInt(17);
            boolean hasPtz = read >= 68 && (resp[67] & 0xFF) != 0;

            if (cmd != 1168) {
                throw new AuthProbeRetryException("Respuesta inesperada del servidor auth (cmd=" + cmd + ")");
            }
            if (loginResult == 1001) {
                AuthResult r = new AuthResult();
                r.authTicket = authTicket;
                r.session = session;
                r.version = version;
                r.hasPtz = hasPtz;
                return r;
            } else if (loginResult == 1011) {
                throw new AuthProbeRetryException("Usuario rechazado por la cámara (código 1011)");
            } else if (loginResult == 1012) {
                if (!extended) {
                    throw new AuthProbeRetryException("Contraseña rechazada en modo v2 (1012)");
                }
                throw new PermanentV380Exception("Contraseña incorrecta (código 1012). Verificá la contraseña del dispositivo.");
            } else if (loginResult == 1018) {
                throw new PermanentV380Exception("ID de cámara inválido (código 1018). Verificá el Device ID.");
            } else {
                throw new AuthProbeRetryException("Autenticación rechazada (código " + loginResult + ", val=" + resultValue + ")");
            }
        } finally {
            activeAuthSocket = null;
        }
    }

    public static byte[] buildLoginPacket(int deviceId, String user, String password,
                                          int versionByte, boolean extended) throws Exception {
        int packetSize = extended ? 520 : 256;
        byte[] buf = new byte[packetSize];
        ByteBuffer bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);

        bb.putInt(0, 1167);
        bb.putInt(4, 1022);
        buf[8] = (byte) (versionByte & 0xFF);
        bb.putInt(9, 1);
        bb.putInt(13, deviceId);

        if (extended) {
            String now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            putFixedAscii(buf, 17, 32, now);
        }

        putFixedAscii(buf, 49, 32, user);

        byte[] encPwd = extended
                ? V380Auth.encryptPasswordExtended(password)
                : V380Auth.encryptPasswordClassic(password);
        int maxPwdLen = extended ? 64 : 32;
        System.arraycopy(encPwd, 0, buf, 81, Math.min(encPwd.length, maxPwdLen));
        return buf;
    }

    public static byte[] buildStreamLoginPacket(int deviceId, int authTicket, boolean hdQuality) {
        byte[] buf = new byte[256];
        ByteBuffer bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(0, 301);
        bb.putInt(4, deviceId);
        bb.putInt(8, 0);
        bb.putShort(12, (short) 20);
        bb.putInt(14, authTicket);
        bb.putInt(18, 0);
        bb.putInt(22, 4096 + 1);
        bb.putInt(26, hdQuality ? 1 : 0);
        bb.putInt(30, 0);
        return buf;
    }

    public static byte[] buildStreamStartPacket(int v21) {
        byte[] buf = new byte[256];
        ByteBuffer bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(0, 303);
        bb.putInt(4, v21);
        return buf;
    }

    private void connectAndStream() throws Exception {
        AuthResult auth = authenticate();
        if (!running.get()) return;
        listener.onStatus("Autenticado (v" + auth.version + "). Iniciando stream...");

        try (Socket streamSock = new Socket()) {
            activeStreamSocket = streamSock;
            streamSock.connect(new InetSocketAddress(ip, port), 5000);
            streamSock.setTcpNoDelay(true);
            streamSock.setSoTimeout(8000);

            OutputStream out = streamSock.getOutputStream();
            InputStream in = streamSock.getInputStream();

            out.write(buildStreamLoginPacket(deviceId, auth.authTicket, hdQuality));
            out.flush();

            byte[] loginRespBuf = new byte[412];
            int nRead = readAtLeast(in, loginRespBuf, 16);
            if (nRead < 16) {
                throw new IOException("Respuesta de stream incompleta (" + nRead + " bytes)");
            }

            ByteBuffer rb = ByteBuffer.wrap(loginRespBuf).order(ByteOrder.LITTLE_ENDIAN);
            int cmd = rb.getInt(0);
            int v21 = rb.getInt(4);
            int fps = rb.getShort(8) & 0xFFFF;
            int width = nRead >= 14 ? rb.getInt(10) : 1280;
            int height = nRead >= 18 ? rb.getInt(14) : 720;

            if (cmd != 401) {
                throw new IOException("Stream login esperaba 401, recibió " + cmd);
            }
            if (v21 != 402 && v21 != 1001 && v21 != -11 && v21 != -12) {
                throw new IOException("Stream login rechazado (código " + v21 + ")");
            }

            out.write(buildStreamStartPacket(v21));
            out.flush();

            listener.onStreamInfo(
                    width > 0 && width <= 4096 ? width : 1280,
                    height > 0 && height <= 4096 ? height : 720,
                    fps > 0 && fps <= 60 ? fps : 20,
                    auth.hasPtz,
                    "H.264/H.265"
            );
            listener.onStatus("Conectado • esperando primer frame de video...");

            ByteArrayOutputStream vFrame = new ByteArrayOutputStream(16384);
            ByteArrayOutputStream aFrame = new ByteArrayOutputStream(4096);
            byte[] hdr = new byte[12];
            int encryptedSuspectCount = 0;

            while (running.get()) {
                byte[] pendingCmd;
                while ((pendingCmd = commandQueue.poll()) != null) {
                    out.write(pendingCmd);
                    out.flush();
                }

                readFully(in, hdr, 0, 12);
                int tag = hdr[0] & 0xFF;

                if (tag == 0x7f) {
                    int type = hdr[1] & 0xFF;
                    int totalFrame = ((hdr[4] & 0xFF) << 8) | (hdr[3] & 0xFF);
                    int curFrame   = ((hdr[6] & 0xFF) << 8) | (hdr[5] & 0xFF);
                    int len        = ((hdr[8] & 0xFF) << 8) | (hdr[7] & 0xFF);

                    if (len == 0 || len > MAX_CHUNK_BYTES || totalFrame == 0 || curFrame >= totalFrame) {
                        vFrame.reset();
                        aFrame.reset();
                        continue;
                    }

                    byte[] chunk = new byte[len];
                    readFully(in, chunk, 0, len);

                    if (type == 0x00 || type == 0x01 || type == 0x34 || type == 0x35) {
                        if (curFrame == 0) vFrame.reset();
                        if (vFrame.size() + len > MAX_VIDEO_FRAME_BYTES) {
                            vFrame.reset();
                            continue;
                        }
                        vFrame.write(chunk);
                        if (curFrame == totalFrame - 1) {
                            byte[] assembled = vFrame.toByteArray();
                            vFrame.reset();

                            int startIdx = findAnnexBStart(assembled);
                            if (startIdx >= 0) {
                                encryptedSuspectCount = 0;
                                byte[] nalPayload = startIdx == 0 ? assembled : slice(assembled, startIdx);
                                boolean isHevc = detectHevc(nalPayload);
                                listener.onVideoFrame(nalPayload, type == 0x00 || type == 0x34, isHevc);
                            } else {
                                encryptedSuspectCount++;
                                if (encryptedSuspectCount >= 12) {
                                    throw new PermanentV380Exception(
                                            "El firmware de esta cámara V380 Pro cifra el stream LAN (sin cabecera H.264/H.265 visible). " +
                                            "CamLibre no elude cifrados propietarios; probá habilitar RTSP oficial vía 'ceshi.ini' si tu firmware lo admite."
                                    );
                                }
                            }
                        }
                    } else if (type == 0x16) {
                        if (curFrame == 0) aFrame.reset();
                        if (aFrame.size() + len > MAX_AUDIO_FRAME_BYTES) {
                            aFrame.reset();
                            continue;
                        }
                        aFrame.write(chunk);
                        if (curFrame == totalFrame - 1) {
                            byte[] rawAudio = aFrame.toByteArray();
                            aFrame.reset();
                            if (rawAudio.length > 20) {
                                listener.onAudioFrame(slice(rawAudio, 20));
                            }
                        }
                    }
                } else if (tag == 0x6f) {
                    try { Thread.sleep(15); } catch (InterruptedException ignored) { break; }
                } else if (tag == 0x1f) {
                    // Metadata/control info tag - safely ignored
                } else if (tag == 0x9c) {
                    throw new PermanentV380Exception(
                            "Firmware V380 Pro rechazó el inicio de stream LAN (0x9c / -11). " +
                            "Probá habilitar RTSP estándar mediante 'ceshi.ini' desde la pantalla principal."
                    );
                } else {
                    throw new IOException(String.format(Locale.US, "Paquete de stream desconocido 0x%02x", tag));
                }
            }
        } finally {
            activeStreamSocket = null;
        }
    }

    private static void closeQuietly(Socket s) {
        if (s != null) {
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    private static void putFixedAscii(byte[] dst, int offset, int maxLen, String value) {
        if (value == null) return;
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(bytes, 0, dst, offset, Math.min(bytes.length, maxLen - 1));
    }

    private static int readAtLeast(InputStream in, byte[] buf, int minBytes) throws IOException {
        int total = 0;
        while (total < minBytes) {
            int n = in.read(buf, total, buf.length - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }

    private static void readFully(InputStream in, byte[] buf, int off, int len) throws IOException {
        int read = 0;
        while (read < len) {
            int n = in.read(buf, off + read, len - read);
            if (n < 0) throw new EOFException("Conexión cerrada por la cámara");
            read += n;
        }
    }

    public static int findAnnexBStart(byte[] data) {
        if (data == null || data.length < 4) return -1;
        int limit = Math.min(data.length - 4, 64);
        for (int i = 0; i <= limit; i++) {
            if (data[i] == 0x00 && data[i + 1] == 0x00) {
                if (data[i + 2] == 0x01) return i;
                if (data[i + 2] == 0x00 && data[i + 3] == 0x01) return i;
            }
        }
        return -1;
    }

    public static boolean detectHevc(byte[] annexB) {
        if (annexB == null || annexB.length < 5) return false;
        int i = 0;
        while (i < Math.min(annexB.length - 5, 128)) {
            int startLen = 0;
            if (annexB[i] == 0 && annexB[i + 1] == 0 && annexB[i + 2] == 0 && annexB[i + 3] == 1) startLen = 4;
            else if (annexB[i] == 0 && annexB[i + 1] == 0 && annexB[i + 2] == 1) startLen = 3;
            if (startLen > 0) {
                int nalIdx = i + startLen;
                int h264Type = annexB[nalIdx] & 0x1F;
                int h265Type = (annexB[nalIdx] >> 1) & 0x3F;
                if (h264Type == 7 || h264Type == 8 || h264Type == 5) return false;
                if (h265Type == 32 || h265Type == 33 || h265Type == 34 || h265Type == 19 || h265Type == 20) return true;
                i = nalIdx + 1;
            } else {
                i++;
            }
        }
        return false;
    }

    private static byte[] slice(byte[] src, int offset) {
        byte[] out = new byte[src.length - offset];
        System.arraycopy(src, offset, out, 0, out.length);
        return out;
    }

    private String sanitize(String msg) {
        return UrlSanitizer.sanitizeText(msg, password);
    }
}
