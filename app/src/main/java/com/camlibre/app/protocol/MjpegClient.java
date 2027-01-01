package com.camlibre.app.protocol;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Universal HTTP MJPEG (multipart/x-mixed-replace) & JPEG snapshot polling client.
 * Compatible with ESP32-CAM, IP Webcam, local HTTP cameras, and NVR MJPEG bridges.
 */
public class MjpegClient {

    public interface Listener {
        void onStatus(String status);
        void onFrame(Bitmap bitmap);
        void onError(String message);
    }

    private final String urlStr;
    private final String username;
    private final String password;
    private final Listener listener;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread workerThread;

    public MjpegClient(String urlStr, String username, String password, Listener listener) {
        this.urlStr = urlStr;
        this.username = username != null ? username : "";
        this.password = password != null ? password : "";
        this.listener = listener;
    }

    public void start() {
        if (!running.compareAndSet(false, true)) return;
        workerThread = new Thread(this::runLoop, "MjpegClient-Worker");
        workerThread.start();
    }

    public void stop() {
        running.set(false);
        if (workerThread != null) workerThread.interrupt();
    }

    private void runLoop() {
        while (running.get()) {
            HttpURLConnection conn = null;
            try {
                listener.onStatus("Conectando HTTP/MJPEG...");
                URL url = new URL(urlStr.trim());
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "CamLibre/1.0");
                if (!username.isEmpty()) {
                    String creds = username + ":" + password;
                    String b64 = Base64.getEncoder().encodeToString(creds.getBytes(StandardCharsets.UTF_8));
                    conn.setRequestProperty("Authorization", "Basic " + b64);
                }
                int code = conn.getResponseCode();
                if (code != 200) {
                    throw new Exception("HTTP " + code + " al conectar con la cámara");
                }
                String contentType = conn.getContentType();
                listener.onStatus("Conectado en vivo • HTTP/MJPEG");

                if (contentType != null && contentType.toLowerCase().contains("image/jpeg")) {
                    // Single snapshot endpoint: poll smoothly
                    try (InputStream is = conn.getInputStream()) {
                        Bitmap bmp = BitmapFactory.decodeStream(is);
                        if (bmp != null) listener.onFrame(bmp);
                    }
                    Thread.sleep(250);
                } else {
                    // Continuous multipart MJPEG stream: scan for JPEG SOI (FFD8) .. EOI (FFD9)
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
                                frameBuf.write(cur);
                                if (prev == 0xFF && cur == 0xD9) {
                                    byte[] jpg = frameBuf.toByteArray();
                                    Bitmap bmp = BitmapFactory.decodeByteArray(jpg, 0, jpg.length);
                                    if (bmp != null) listener.onFrame(bmp);
                                    inJpeg = false;
                                }
                            }
                            prev = cur;
                        }
                    }
                }
            } catch (Exception e) {
                if (!running.get()) break;
                listener.onError("MJPEG: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
                try { Thread.sleep(2000); } catch (InterruptedException ie) { break; }
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
    }
}
