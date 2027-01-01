package com.camlibre.app.protocol;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.camlibre.app.security.UrlSanitizer;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Universal HTTP MJPEG (multipart/x-mixed-replace) & JPEG snapshot polling client.
 *
 * Hardened in v1.0.1:
 * - Strict 4 MB JPEG frame buffer limit (prevents OOM on malformed streams).
 * - Pre-decodes image bounds (rejects > 4096x4096; downsamples > 1920px cleanly).
 * - Disables automatic cross-host redirects so Basic auth credentials never leak.
 * - Cancels active HttpURLConnection immediately on stop().
 * - Stops immediately on HTTP 401/403/404 and tracks live FPS/bitrate stats.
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

    private final String urlStr;
    private final String username;
    private final String password;
    private final Listener listener;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile HttpURLConnection activeConn;
    private Thread workerThread;

    public MjpegClient(String urlStr, String username, String password, Listener listener) {
        UrlSanitizer.ParsedUrl parsed = UrlSanitizer.extractAndStripCredentials(urlStr);
        this.urlStr = parsed.cleanUrl;
        String u = (username != null && !username.isEmpty()) ? username : parsed.username;
        String p = (password != null && !password.isEmpty()) ? password : parsed.password;
        this.username = u != null ? u : "";
        this.password = p != null ? p : "";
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

    private static class PermanentHttpException extends IOException {
        PermanentHttpException(String message) { super(message); }
    }

    private void runLoop() {
        int attempt = 0;
        long statsWindowStart = System.currentTimeMillis();
        int framesInWindow = 0;
        long bytesInWindow = 0;

        while (running.get()) {
            HttpURLConnection conn = null;
            try {
                if (attempt > 0) {
                    listener.onReconnecting(attempt);
                }
                listener.onStatus("Conectando HTTP/MJPEG...");
                conn = openSafeConnection(urlStr);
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
                    Thread.sleep(250);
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
                                    // Abort oversized frame cleanly to prevent OOM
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

                                    Bitmap bmp = decodeSafeBitmap(jpg);
                                    if (bmp != null) {
                                        framesInWindow++;
                                        listener.onFrame(bmp, bmp.getWidth(), bmp.getHeight());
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

    /**
     * Opens an HTTP connection with manual redirect validation so Basic Auth
     * credentials are NEVER forwarded to a different host or downgraded from HTTPS to HTTP.
     */
    private HttpURLConnection openSafeConnection(String targetUrl) throws IOException {
        URL current = new URL(targetUrl.trim());
        for (int hops = 0; hops <= MAX_REDIRECTS; hops++) {
            HttpURLConnection conn = (HttpURLConnection) current.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "CamLibre/1.0.1");
            if (!username.isEmpty()) {
                String creds = username + ":" + password;
                String b64 = Base64.getEncoder().encodeToString(creds.getBytes(StandardCharsets.UTF_8));
                conn.setRequestProperty("Authorization", "Basic " + b64);
            }

            int code = conn.getResponseCode();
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
            return -1; // invalid / excessive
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

    private String sanitize(String msg) {
        return UrlSanitizer.sanitizeText(msg, password);
    }
}
