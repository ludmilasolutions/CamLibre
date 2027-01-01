package com.camlibre.app.nvr;

import android.os.Build;

import com.camlibre.app.media.Mp4IntegrityChecker;
import com.camlibre.app.nvr.RecordingIndexRepository.SegmentRecord;
import com.camlibre.app.resources.ResourceBudgetManager;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Historical Local Playback & Multi-Camera Playback Coordinator (Fase L & Fase M).
 *
 * - Exposes only truly supported playback speeds (0.5x, 1x, 1.5x, 2x, 4x on Android API 23+).
 * - Advances deterministically across sequential segments while honestly flagging gaps,
 *   codec/resolution switches, missing audio, or corrupt/unavailable files.
 * - Multi-camera historical playback caps concurrent players to the Smart Resource Manager
 *   decoder budget (never starving active live recordings) and automatically falls back
 *   to sequential playback when the device only permits 1 decoder.
 */
public final class PlaybackEngine {

    public static final float[] SUPPORTED_SPEEDS = {0.5f, 1.0f, 1.5f, 2.0f, 4.0f};

    public static final class SegmentTransition {
        public final SegmentRecord nextSegment;
        public final boolean hasDiscontinuityGap;
        public final long gapMs;
        public final boolean codecOrResolutionChanged;
        public final String notice;

        public SegmentTransition(SegmentRecord nextSegment, boolean hasDiscontinuityGap,
                                 long gapMs, boolean codecOrResolutionChanged, String notice) {
            this.nextSegment = nextSegment;
            this.hasDiscontinuityGap = hasDiscontinuityGap;
            this.gapMs = Math.max(0L, gapMs);
            this.codecOrResolutionChanged = codecOrResolutionChanged;
            this.notice = notice != null ? notice : "";
        }
    }

    public static final class MultiPlaybackPlan {
        public final int requestedCameras;
        public final int permittedSimultaneous;
        public final boolean sequentialFallbackRequired;
        public final String explanation;

        public MultiPlaybackPlan(int requestedCameras, int permittedSimultaneous,
                                 boolean sequentialFallbackRequired, String explanation) {
            this.requestedCameras = requestedCameras;
            this.permittedSimultaneous = permittedSimultaneous;
            this.sequentialFallbackRequired = sequentialFallbackRequired;
            this.explanation = explanation;
        }
    }

    private final List<SegmentRecord> playlist = new ArrayList<>();
    private int currentIndex = -1;
    private float currentSpeed = 1.0f;
    private boolean muted = false;

    public static float[] getSupportedPlaybackSpeeds(int androidSdkInt) {
        if (androidSdkInt >= Build.VERSION_CODES.M) {
            return SUPPORTED_SPEEDS.clone();
        }
        return new float[]{1.0f};
    }

    public static float clampSupportedSpeed(float requested, int androidSdkInt) {
        float[] avail = getSupportedPlaybackSpeeds(androidSdkInt);
        float best = 1.0f;
        float bestDiff = Float.MAX_VALUE;
        for (float s : avail) {
            float d = Math.abs(s - requested);
            if (d < bestDiff) { bestDiff = d; best = s; }
        }
        return best;
    }

    public synchronized void loadSegmentsAscending(List<SegmentRecord> segments) {
        playlist.clear();
        if (segments != null) {
            for (SegmentRecord s : segments) {
                if (s != null && s.state != RecordingState.DELETED) {
                    playlist.add(s);
                }
            }
            Collections.sort(playlist, Comparator.comparingLong(s -> s.startMs));
        }
        currentIndex = playlist.isEmpty() ? -1 : 0;
    }

    public synchronized SegmentRecord getCurrentSegment() {
        if (currentIndex < 0 || currentIndex >= playlist.size()) return null;
        return playlist.get(currentIndex);
    }

    public synchronized int getCurrentIndex() { return currentIndex; }
    public synchronized int getPlaylistSize() { return playlist.size(); }
    public synchronized float getCurrentSpeed() { return currentSpeed; }
    public synchronized boolean isMuted() { return muted; }

    public synchronized void setSpeed(float speed, int androidSdkInt) {
        this.currentSpeed = clampSupportedSpeed(speed, androidSdkInt);
    }

    public synchronized void setMuted(boolean muted) {
        this.muted = muted;
    }

    public synchronized boolean selectSegmentById(String segmentId) {
        if (segmentId == null) return false;
        for (int i = 0; i < playlist.size(); i++) {
            if (segmentId.equals(playlist.get(i).segmentId)) {
                currentIndex = i;
                return true;
            }
        }
        return false;
    }

    /**
     * Advances to the next playable segment, honestly reporting gaps, codec/resolution switches,
     * and skipping corrupt/missing files with an explicit user-visible explanation.
     */
    public synchronized SegmentTransition advanceToNextSegment(boolean validateDiskFile) {
        SegmentRecord prev = getCurrentSegment();
        if (playlist.isEmpty() || currentIndex < 0 || currentIndex + 1 >= playlist.size()) {
            return new SegmentTransition(null, false, 0L, false, "Fin de las grabaciones disponibles");
        }
        int skipped = 0;
        for (int idx = currentIndex + 1; idx < playlist.size(); idx++) {
            SegmentRecord cand = playlist.get(idx);
            if ("UNAVAILABLE".equals(cand.integrityStatus) || "CORRUPT".equals(cand.integrityStatus)) {
                skipped++;
                continue;
            }
            if (validateDiskFile && cand.filePath != null && !cand.filePath.isEmpty()) {
                Mp4IntegrityChecker.ValidationResult check = Mp4IntegrityChecker.validateMp4(new File(cand.filePath));
                if (!check.valid) {
                    skipped++;
                    continue;
                }
            }
            currentIndex = idx;
            long gap = (prev != null && prev.endMs > 0 && cand.startMs > prev.endMs)
                    ? (cand.startMs - prev.endMs) : 0L;
            boolean hasGap = gap >= 3_000L;
            boolean fmtChanged = prev != null && (
                    !safeStr(prev.codec).equals(safeStr(cand.codec))
                            || !safeStr(prev.resolution).equals(safeStr(cand.resolution)));
            StringBuilder note = new StringBuilder();
            if (skipped > 0) note.append("Omitidos ").append(skipped).append(" segmento(s) no disponibles. ");
            if (hasGap) note.append("Discontinuidad de ").append(gap / 1000L).append(" s. ");
            if (fmtChanged) note.append("Cambio de formato/resolución (").append(cand.codec).append(" ").append(cand.resolution).append("). ");
            if (!cand.hasAudio) note.append("Solo video (sin audio).");
            return new SegmentTransition(cand, hasGap, gap, fmtChanged, note.toString().trim());
        }
        return new SegmentTransition(null, false, 0L, false,
                "No hay más segmentos válidos (" + skipped + " corruptos o no disponibles)");
    }

    public synchronized SegmentRecord stepPreviousSegment() {
        if (currentIndex <= 0) return getCurrentSegment();
        currentIndex--;
        return playlist.get(currentIndex);
    }

    /**
     * Evaluates Multi-Camera Historical Playback capacity (up to 4 cameras) under Smart Resource Manager 2.0,
     * never starving active recordings and offering sequential fallback on constrained hardware.
     */
    public static MultiPlaybackPlan planMultiCameraPlayback(int requestedCameras,
                                                            ResourceBudgetManager.ResourceBudget budget,
                                                            int activeLiveRecordings) {
        int clampedReq = Math.max(1, Math.min(4, requestedCameras));
        int maxHistorical = budget != null ? budget.maxHistoricalPlaybacks : 1;
        // Never starve active recordings: reserve budget if multiple recordings are running
        int available = Math.max(1, Math.min(clampedReq, maxHistorical));
        if (activeLiveRecordings >= 2 && available > 2) {
            available = 2;
        }
        boolean seqFallback = clampedReq > 1 && available == 1;
        String msg = seqFallback
                ? "El dispositivo prioriza estabilidad: reproducción histórica en modo secuencial (1 cámara por vez)."
                : ("Reproducción histórica simultánea: hasta " + available + " cámaras (sincronización aproximada).");
        return new MultiPlaybackPlan(clampedReq, available, seqFallback, msg);
    }

    private static String safeStr(String s) {
        return s != null ? s : "";
    }
}
