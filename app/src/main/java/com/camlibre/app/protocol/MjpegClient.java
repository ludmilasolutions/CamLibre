package com.camlibre.app.protocol;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.engine.ProbeResult;
import com.camlibre.app.engine.StreamDescriptor;
import com.camlibre.app.protocol.onvif.OnvifAuth;
import com.camlibre.app.security.UrlSanitizer;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.SSLException;

/**
 * Universal HTTP/HTTPS MJPEG (multipart/x-mixed-replace) & JPEG snapshot client (Engine 2.0).
 *
 * Preserves ALL Mission 00 protections plus Mission 01 enhancements:
 * - HTTP & HTTPS with strict system certificate validation (never silently accepts invalid TLS).
 * - Basic & HTTP Digest authentication fallback.
 * - Optional FPS pacing cap to protect CPU/battery on high-rate ESP32-CAM / LAN servers.
 * - Synchronous bounded probe() for Smart Onboarding.
 */
public class MjpegClient {

    public interface Listener {
        void onStatus(String status);
        void onReconnecting(int attempt);
        void onFrame(Bitmap bitmap, int width, int height);
        void onStats(int fps, int kbps);
        void onError(String message, boolean permanent);
    }

    public static final int MAX_JPEG_BYTES = 4 * 1024 * 1024;
    public static final int MAX_IMAGE_DIMENSION = 4096;
    public static final int TARGET_MAX_DIMENSION = 1920;
    public static final int MAX_REDIRECTS = 3;
    public static final int MAX_CONSECUTIVE_RETRIES = 8;
    public static final int DEFAULT_MAX_FPS = 20;

    private final String urlStr;
    private final String username;
    private final String password;
    private final Listener listener;
    private final int maxFps;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile HttpURLConnection activeConn;
    private Thread workerThread;

    public MjpegClient(String urlStr, String username, String password, Listener listener) {
        this(urlStr, username, password, DEFAULT_MAX_FPS, listener);
    }

    public MjpegClient(String urlStr, String username, String password, int maxFps, Listener listener) {
        UrlSanitizer.ParsedUrl parsed = UrlSanitizer.extractAndStripCredentials(urlStr);
        this.urlStr = parsed.cleanUrl;
        String u = (username != null && !username.isEmpty()) ? username : parsed.username;
        String p = (password != null && !password.isEmpty()) ? password : parsed.password;
        this.username = u != null ? u : "";
        this.password = p != null ? p : "";
        this.maxFps = Math.max(1, Math.min(30, maxFps));
        this.listener = listener;
    }

    public synchronized void start() {
        if (!running.compareAndSet(false, true)) return;
        workerThread = new Thread(this::runLoop, "MjpegClient-Worker");
        workerThread.start();
    }

    public synchronized void stop() {
        running.set(false);
        HttpURLConnection conn = activeConn;
        activeConn = null;
        if (conn != null) {
            try { conn.disconnect(); } catch (Exception ignored) {}
        }
        if (workerThread != null) {
            workerThread.interrupt();
            workerThread = null;
        }
    }

    public ProbeResult probe(int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = openSafeConnection(urlStr, timeoutMs);
            int code = conn.getResponseCode();
            if (code == 401 || code == 403) {
                return ProbeResult.fail(CameraProtocol.MJPEG, CameraError.of(CameraError.Code.AUTH_FAILED, "HTTP " + code));
            }
            if (code == 404) {
                return ProbeResult.fail(CameraProtocol.MJPEG, CameraError.of(CameraError.Code.NOT_FOUND, "Ruta HTTP 404"));
            }
            if (code != 200) {
                return ProbeResult.fail(CameraProtocol.MJPEG, CameraError.of(CameraError.Code.STREAM_INCOMPATIBLE, "HTTP " + code));
            }
            String ct = conn.getContentType();
            String lowerCt = ct != null ? ct.toLowerCase(Locale.US) : "";
            boolean isMjpeg = lowerCt.contains("multipart/x-mixed-replace") || lowerCt.contains("image/jpeg");
            if (!isMjpeg) {
                return ProbeResult.fail(CameraProtocol.MJPEG,
                        CameraError.of(CameraError.Code.STREAM_INCOMPATIBLE, "Content-Type no es MJPEG/JPEG (" + ct + ")"));
            }
            boolean secure = urlStr.toLowerCase(Locale.US).startsWith("https://");
            CameraCapabilities caps = CameraCapabilities.builder()
                    .video(true)
                    .snapshots(true)
                    .recording(false)
                    .authentication(true)
                    .secureTransport(secure)
                    .build();
            StreamDescriptor sd = new StreamDescriptor(
                    "http-mjpeg", lowerCt.contains("image/jpeg") ? "Snapshot JPEG" : "HTTP MJPEG",
                    urlStr, lowerCt.contains("image/jpeg") ? urlStr : "",
                    "MJPEG", "", 0, 0, maxFps, 0, true, secure ? "HTTPS" : "HTTP"
            );
            return ProbeResult.ok(CameraProtocol.MJPEG)
                    .resolvedEndpoint(urlStr)
                    .capabilities(caps)
                    .addStream(sd)
                    .streamVerified(true)
                    .build();
        } catch (PermanentHttpException phe) {
            return ProbeResult.fail(CameraProtocol.MJPEG,
                    CameraError.of(CameraError.Code.UNAUTHORIZED_ENDPOINT, sanitize(phe.getMessage())));
        } catch (SSLException ssle) {
            return ProbeResult.fail(CameraProtocol.MJPEG,
                    CameraError.of(CameraError.Code.CERTIFICATE_ERROR, sanitize(ssle.getMessage())));
        } catch (SocketTimeoutException ste) {
            return ProbeResult.fail(CameraProtocol.MJPEG, CameraError.of(CameraError.Code.TIMEOUT, "Timeout HTTP/MJPEG"));
        } catch (Exception e) {
            return ProbeResult.fail(CameraProtocol.MJPEG, CameraError.of(CameraError.Code.OFFLINE, sanitize(e.getMessage())));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static class PermanentHttpException extends IOException {
        PermanentHttpException(String message) { super(message); }
    }

    private void runLoop() {
        int attempt = 0;
        long statsWindowStart = System.currentTimeMillis();
        int framesInWindow = 0;
        long bytesInWindow = 0;
        long minFrameIntervalMs = 1000L / maxFps;
        long lastRenderedMs = 0L;

        while (running.get()) {
            HttpURLConnection conn = null;
            try {
                if (attempt > 0) {
                    listener.onReconnecting(attempt);
                }
                listener.onStatus("Conectando HTTP/MJPEG...");
                conn = openSafeConnection(urlStr, 6000);
                activeConn = conn;

                int code = conn.getResponseCode();
                if (code == 401 || code == 403) {
                    throw new PermanentHttpException("Credenciales HTTP rechazadas (HTTP " + code + ")");
                }
                if (code == 404) {
                    throw new PermanentHttpException("Ruta HTTP/MJPEG no encontrada (HTTP 404)");
                }
                if (code != 200) {
                    throw new IOException("HTTP " + code + " al conectar con la cámara");
                }

                attempt = 0;
                String contentType = conn.getContentType();
                listener.onStatus("Conectado en vivo • HTTP/MJPEG");

                if (contentType != null && contentType.toLowerCase(Locale.US).contains("image/jpeg")) {
                    byte[] jpg = readBoundedStream(conn.getInputStream(), MAX_JPEG_BYTES);
                    if (jpg != null && jpg.length > 0) {
                        bytesInWindow += jpg.length;
                        Bitmap bmp = decodeSafeBitmap(jpg);
                        if (bmp != null) {
                            framesInWindow++;
                            listener.onFrame(bmp, bmp.getWidth(), bmp.getHeight());
                        }
                    }
                    long now = System.currentTimeMillis();
                    if (now - statsWindowStart >= 1000) {
                        int fps = (int) Math.round(framesInWindow * 1000.0 / (now - statsWindowStart));
                        int kbps = (int) Math.round((bytesInWindow * 8.0) / (now - statsWindowStart));
                        listener.onStats(fps, kbps);
                        framesInWindow = 0;
                        bytesInWindow = 0;
                        statsWindowStart = now;
                    }
                    Thread.sleep(Math.max(200L, minFrameIntervalMs));
                } else {
                    try (BufferedInputStream bis = new BufferedInputStream(conn.getInputStream(), 32768)) {
                        ByteArrayOutputStream frameBuf = new ByteArrayOutputStream(65536);
                        boolean inJpeg = false;
                        int prev = -1;
                        int cur;
                        while (running.get() && (cur = bis.read()) >= 0) {
                            if (!inJpeg) {
                                if (prev == 0xFF && cur == 0xD8) {
                                    frameBuf.reset();
                                    frameBuf.write(0xFF);
                                    frameBuf.write(0xD8);
                                    inJpeg = true;
                                }
                            } else {
                                if (frameBuf.size() >= MAX_JPEG_BYTES) {
                                    frameBuf.reset();
                                    inJpeg = false;
                                    prev = cur;
                                    continue;
                                }
                                frameBuf.write(cur);
                                if (prev == 0xFF && cur == 0xD9) {
                                    byte[] jpg = frameBuf.toByteArray();
                                    frameBuf.reset();
                                    inJpeg = false;
                                    bytesInWindow += jpg.length;

                                    long now = System.currentTimeMillis();
                                    if (now - lastRenderedMs >= minFrameIntervalMs) {
                                        lastRenderedMs = now;
                                        Bitmap bmp = decodeSafeBitmap(jpg);
                                        if (bmp != null) {
                                            framesInWindow++;
                                            listener.onFrame(bmp, bmp.getWidth(), bmp.getHeight());
                                        }
                                    }

                                    if (now - statsWindowStart >= 1000) {
                                        int fps = (int) Math.round(framesInWindow * 1000.0 / (now - statsWindowStart));
                                        int kbps = (int) Math.round((bytesInWindow * 8.0) / (now - statsWindowStart));
                                        listener.onStats(fps, kbps);
                                        framesInWindow = 0;
                                        bytesInWindow = 0;
                                        statsWindowStart = now;
                                    }
                                }
                            }
                            prev = cur;
                        }
                    }
                }
            } catch (PermanentHttpException pe) {
                if (!running.get()) break;
                listener.onError(sanitize("MJPEG: " + pe.getMessage()), true);
                break;
            } catch (SSLException ssle) {
                if (!running.get()) break;
                listener.onError(sanitize("HTTPS error de certificado: " + ssle.getMessage()), true);
                break;
            } catch (Exception e) {
                if (!running.get()) break;
                attempt++;
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                if (attempt > MAX_CONSECUTIVE_RETRIES) {
                    listener.onError(sanitize("MJPEG: " + msg + " (límite de reintentos alcanzado)"), true);
                    break;
                }
                listener.onError(sanitize("MJPEG: " + msg), false);
                int waitMs = Math.min(15000, 1500 * attempt);
                try { Thread.sleep(waitMs); } catch (InterruptedException ie) { break; }
            } finally {
                if (conn != null) {
                    try { conn.disconnect(); } catch (Exception ignored) {}
                }
                activeConn = null;
            }
        }
        running.set(false);
    }

    private HttpURLConnection openSafeConnection(String targetUrl, int timeoutMs) throws IOException {
        URL current = new URL(targetUrl.trim());
        String authHeader = null;
        if (!username.isEmpty()) {
            String creds = username + ":" + password;
            authHeader = "Basic " + Base64.getEncoder().encodeToString(creds.getBytes(StandardCharsets.UTF_8));
        }

        for (int hops = 0; hops <= MAX_REDIRECTS; hops++) {
            HttpURLConnection conn = (HttpURLConnection) current.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(Math.max(timeoutMs, 8000));
            conn.setRequestProperty("User-Agent", "CamLibre/1.1.0");
            if (authHeader != null) {
                conn.setRequestProperty("Authorization", authHeader);
            }

            int code = conn.getResponseCode();
            // Handle Digest challenge once if server rejects Basic
            if (code == 401 && !username.isEmpty()) {
                String www = conn.getHeaderField("WWW-Authenticate");
                if (www != null && www.toLowerCase(Locale.US).contains("digest") && (authHeader == null || authHeader.startsWith("Basic "))) {
                    conn.disconnect();
                    try {
                        String path = current.getPath() + (current.getQuery() != null ? "?" + current.getQuery() : "");
                        authHeader = OnvifAuth.buildHttpDigestHeader(www, "GET", path.isEmpty() ? "/" : path, username, password);
                        continue;
                    } catch (Exception ignored) {}
                }
            }
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new IOException("Redirección HTTP sin cabecera Location");
                }
                URL next = new URL(current, location);
                if (!isRedirectSafe(current, next)) {
                    throw new PermanentHttpException("Redirección HTTP bloqueada por seguridad (cambio de host o protocolo)");
                }
                current = next;
                continue;
            }
            return conn;
        }
        throw new IOException("Demasiadas redirecciones HTTP");
    }

    public static boolean isRedirectSafe(URL from, URL to) {
        if (from == null || to == null) return false;
        if (!from.getHost().equalsIgnoreCase(to.getHost())) return false;
        if ("https".equalsIgnoreCase(from.getProtocol()) && !"https".equalsIgnoreCase(to.getProtocol())) {
            return false;
        }
        return true;
    }

    public static byte[] readBoundedStream(InputStream is, int maxBytes) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(32768);
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) {
            if (baos.size() + n > maxBytes) {
                throw new IOException("Imagen JPEG excede límite máximo (" + (maxBytes / (1024 * 1024)) + " MB)");
            }
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }

    public static int computeSafeSampleSize(int width, int height, int maxAllowed, int targetMax) {
        if (width <= 0 || height <= 0 || width > maxAllowed || height > maxAllowed) {
            return -1;
        }
        int sample = 1;
        int w = width;
        int h = height;
        while (w > targetMax || h > targetMax) {
            sample *= 2;
            w /= 2;
            h /= 2;
        }
        return sample;
    }

    private static Bitmap decodeSafeBitmap(byte[] jpg) {
        if (jpg == null || jpg.length < 4) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(jpg, 0, jpg.length, bounds);

        int sampleSize = computeSafeSampleSize(bounds.outWidth, bounds.outHeight, MAX_IMAGE_DIMENSION, TARGET_MAX_DIMENSION);
        if (sampleSize < 1) return null;

        BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
        decodeOpts.inSampleSize = sampleSize;
        decodeOpts.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(jpg, 0, jpg.length, decodeOpts);
    }

    /**
     * Fetches a single authorized JPEG snapshot with full redirect, TLS, auth, and 4 MB memory protections.
     */
    public static Bitmap fetchSingleSnapshot(String snapshotUrl, String username, String password, int timeoutMs) {
        if (snapshotUrl == null || snapshotUrl.trim().isEmpty()) return null;
        MjpegClient tmp = new MjpegClient(snapshotUrl, username, password, 1, null);
        HttpURLConnection conn = null;
        try {
            conn = tmp.openSafeConnection(tmp.urlStr, Math.max(1500, Math.min(8000, timeoutMs)));
            if (conn.getResponseCode() != 200) return null;
            byte[] jpg = readBoundedStream(conn.getInputStream(), MAX_JPEG_BYTES);
            return decodeSafeBitmap(jpg);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Exception ignored) {}
            }
        }
    }

    private String sanitize(String msg) {
        return UrlSanitizer.sanitizeText(msg, password);
    }
}
