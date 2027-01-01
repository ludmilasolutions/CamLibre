package com.camlibre.app.diagnostics;

import com.camlibre.app.security.UrlSanitizer;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight 100% local diagnostic collector (zero external telemetry).
 * Tracks connection state, protocol, codec, real resolution, rendered FPS, bitrate,
 * reconnections, media errors, recording state, and sanitized event log.
 */
public class SessionDiagnostics {

    public static final String APP_VERSION = "1.5.0";
    private static final int MAX_EVENTS = 60;

    private final Deque<String> events = new ArrayDeque<>(MAX_EVENTS);

    private String connectionState = "IDLE";
    private String protocol = "N/A";
    private String codec = "Desconocido";
    private int width = 0;
    private int height = 0;
    private int renderedFps = 0;
    private int bitrateKbps = 0;
    private int reconnections = 0;
    private int mediaErrors = 0;
    private int droppedFrames = 0;
    private String recordingState = "INACTIVA (solo video)";
    private String lastError = "Ninguno";

    public synchronized void reset(String protocol) {
        this.connectionState = "CONECTANDO";
        this.protocol = protocol != null ? protocol : "N/A";
        this.codec = "Detectando...";
        this.width = 0;
        this.height = 0;
        this.renderedFps = 0;
        this.bitrateKbps = 0;
        this.reconnections = 0;
        this.mediaErrors = 0;
        this.droppedFrames = 0;
        this.recordingState = "INACTIVA (solo video)";
        this.lastError = "Ninguno";
        events.clear();
        logEvent("Sesión iniciada (" + this.protocol + ")");
    }

    public synchronized void setConnectionState(String state) {
        this.connectionState = state != null ? state : "DESCONOCIDO";
        logEvent("Estado: " + this.connectionState);
    }

    public synchronized void setCodecAndResolution(String codec, int width, int height) {
        if (codec != null && !codec.isEmpty()) this.codec = codec;
        if (width > 0) this.width = width;
        if (height > 0) this.height = height;
    }

    public synchronized void updateLiveStats(int fps, int kbps, String codec) {
        this.renderedFps = Math.max(0, fps);
        this.bitrateKbps = Math.max(0, kbps);
        if (codec != null && !codec.isEmpty()) this.codec = codec;
    }

    public synchronized void incrementReconnections() {
        this.reconnections++;
        logEvent("Reconexión #" + this.reconnections);
    }

    public synchronized void recordMediaError(String message) {
        this.mediaErrors++;
        String clean = UrlSanitizer.sanitizeText(message);
        this.lastError = clean;
        logEvent("Error multimedia: " + clean);
    }

    public synchronized void incrementDroppedFrames() {
        this.droppedFrames++;
    }

    public synchronized void setRecordingState(String state) {
        this.recordingState = state != null ? state : "INACTIVA";
        logEvent("Grabación: " + this.recordingState);
    }

    public synchronized void recordError(String message) {
        String clean = UrlSanitizer.sanitizeText(message);
        this.lastError = clean;
        logEvent("Error: " + clean);
    }

    public synchronized void logEvent(String message) {
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String sanitized = UrlSanitizer.sanitizeText(message);
        if (events.size() >= MAX_EVENTS) {
            events.removeFirst();
        }
        events.addLast("[" + ts + "] " + sanitized);
    }

    public synchronized String getConnectionState() { return connectionState; }
    public synchronized String getProtocol() { return protocol; }
    public synchronized String getCodec() { return codec; }
    public synchronized int getWidth() { return width; }
    public synchronized int getHeight() { return height; }
    public synchronized int getRenderedFps() { return renderedFps; }
    public synchronized int getBitrateKbps() { return bitrateKbps; }
    public synchronized int getReconnections() { return reconnections; }
    public synchronized int getMediaErrors() { return mediaErrors; }
    public synchronized int getDroppedFrames() { return droppedFrames; }
    public synchronized String getRecordingState() { return recordingState; }
    public synchronized String getLastError() { return lastError; }

    public synchronized List<String> getEventsSnapshot() {
        return new ArrayList<>(events);
    }

    /**
     * Generates a strictly sanitized plain-text report suitable for local copy/export.
     * Guarantees no passwords, tokens, or auth headers leak into the report.
     */
    public synchronized String buildSanitizedReport(int androidSdkInt, String... secretsToMask) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== CamLibre Informe de Diagnóstico Local ===\n");
        sb.append("Versión de app: ").append(APP_VERSION).append("\n");
        sb.append("Android API: ").append(androidSdkInt).append("\n");
        sb.append("Estado de conexión: ").append(connectionState).append("\n");
        sb.append("Protocolo: ").append(protocol).append("\n");
        sb.append("Codec: ").append(codec).append("\n");
        sb.append("Resolución: ").append(width > 0 && height > 0 ? (width + "x" + height) : "Sin determinar").append("\n");
        sb.append("FPS reales renderizados: ").append(renderedFps).append("\n");
        sb.append("Bitrate: ").append(bitrateKbps).append(" kbps\n");
        sb.append("Reconexiones: ").append(reconnections).append("\n");
        sb.append("Errores multimedia: ").append(mediaErrors).append("\n");
        sb.append("Frames descartados (backpressure): ").append(droppedFrames).append("\n");
        sb.append("Estado de grabación: ").append(recordingState).append("\n");
        sb.append("Último error: ").append(lastError).append("\n");
        sb.append("\n--- Eventos recientes (sanitizados) ---\n");
        for (String ev : events) {
            sb.append(ev).append("\n");
        }
        return UrlSanitizer.sanitizeText(sb.toString(), secretsToMask);
    }
}
