package com.camlibre.app.nvr;

import com.camlibre.app.nvr.RecordingIndexRepository.SegmentRecord;
import com.camlibre.app.storage.RecordingsRepository;

import java.util.List;
import java.util.Locale;

/**
 * Storage Forecast Engine (Fase O).
 *
 * Computes conservative storage autonomy estimates strictly from real completed segments.
 * Never fabricates bitrates: explicitly distinguishes MEASURED vs ESTIMATED vs UNAVAILABLE.
 */
public final class StorageForecastEngine {

    public enum DataQuality {
        MEASURED("Medición real"),
        ESTIMATED("Estimación conservadora (+15%)"),
        UNAVAILABLE("Dato no disponible (sin segmentos completados aún)");

        public final String labelEs;
        DataQuality(String labelEs) { this.labelEs = labelEs; }
    }

    public static final class Forecast {
        public final DataQuality quality;
        public final double observedBitrateKbps;
        public final long bytesPerHour;
        public final long bytesPerDay;
        public final long bytesPerWeek;
        public final double estimatedHoursRemaining;
        public final double estimatedDaysRemaining;
        public final int sampleSegmentsUsed;
        public final String summaryEs;

        public Forecast(DataQuality quality, double observedBitrateKbps,
                        long bytesPerHour, long bytesPerDay, long bytesPerWeek,
                        double estimatedHoursRemaining, double estimatedDaysRemaining,
                        int sampleSegmentsUsed, String summaryEs) {
            this.quality = quality;
            this.observedBitrateKbps = observedBitrateKbps;
            this.bytesPerHour = bytesPerHour;
            this.bytesPerDay = bytesPerDay;
            this.bytesPerWeek = bytesPerWeek;
            this.estimatedHoursRemaining = estimatedHoursRemaining;
            this.estimatedDaysRemaining = estimatedDaysRemaining;
            this.sampleSegmentsUsed = sampleSegmentsUsed;
            this.summaryEs = summaryEs;
        }
    }

    /** Conservative +15% margin to absorb VBR spikes (night IR noise, motion bursts). */
    private static final double CONSERVATIVE_MARGIN = 1.15;

    public static Forecast computeForecast(List<SegmentRecord> completedSegments,
                                           int activeRecordingCameras,
                                           long remainingBudgetBytes) {
        if (completedSegments == null || completedSegments.isEmpty()) {
            return new Forecast(DataQuality.UNAVAILABLE, 0.0, 0L, 0L, 0L, 0.0, 0.0, 0,
                    "Sin datos suficientes: completá al menos un segmento grabado para estimar autonomía.");
        }

        long totalBytes = 0L;
        long totalDurationMs = 0L;
        int count = 0;
        for (SegmentRecord seg : completedSegments) {
            if (seg == null || seg.state != RecordingState.COMPLETED) continue;
            if (seg.sizeBytes <= 0L || seg.durationMs <= 0L) continue;
            totalBytes += seg.sizeBytes;
            totalDurationMs += seg.durationMs;
            count++;
        }

        if (count == 0 || totalDurationMs < 1000L) {
            return new Forecast(DataQuality.UNAVAILABLE, 0.0, 0L, 0L, 0L, 0.0, 0.0, 0,
                    "Sin segmentos válidos con duración real para calcular bitrate.");
        }

        double seconds = totalDurationMs / 1000.0;
        double rawBytesPerSec = totalBytes / seconds;
        double rawKbps = (rawBytesPerSec * 8.0) / 1000.0;

        int cams = Math.max(1, activeRecordingCameras);
        double conservativeBytesPerSec = rawBytesPerSec * cams * CONSERVATIVE_MARGIN;
        long perHour = Math.round(conservativeBytesPerSec * 3600.0);
        long perDay = perHour * 24L;
        long perWeek = perDay * 7L;

        long safeRemain = Math.max(0L, remainingBudgetBytes);
        double hoursRem = perHour > 0 ? (safeRemain / (double) perHour) : 0.0;
        double daysRem = hoursRem / 24.0;

        DataQuality dq = (count >= 3 && totalDurationMs >= 60_000L)
                ? DataQuality.MEASURED
                : DataQuality.ESTIMATED;

        String summary = String.format(Locale.US,
                "%s (%d segs, %.0f kbps): ~%s/h • ~%s/día • ~%.1f días restantes",
                dq.labelEs, count, rawKbps,
                RecordingsRepository.formatBytes(perHour),
                RecordingsRepository.formatBytes(perDay),
                daysRem);

        return new Forecast(dq, rawKbps, perHour, perDay, perWeek, hoursRem, daysRem, count, summary);
    }
}
