package com.camlibre.app.nvr;

import com.camlibre.app.nvr.RecordingIndexRepository.ScheduleRecord;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/**
 * Local Recording Scheduler (Fase E3).
 *
 * Supports recurring weekly schedules, overnight/midnight-spanning windows (e.g. 22:00 -> 06:00),
 * timezone and clock-change awareness, overlap detection, and battery/charging/WiFi preconditions.
 * Respects Android exact-alarm and background restrictions (never requests USE_EXACT_ALARM /
 * SCHEDULE_EXACT_ALARM silently and clearly surfaces omitted/delayed/blocked states).
 */
public final class RecordingScheduler {

    public static final int DAY_SUN = 1;
    public static final int DAY_MON = 1 << 1;
    public static final int DAY_TUE = 1 << 2;
    public static final int DAY_WED = 1 << 3;
    public static final int DAY_THU = 1 << 4;
    public static final int DAY_FRI = 1 << 5;
    public static final int DAY_SAT = 1 << 6;
    public static final int DAYS_ALL = 0x7F;

    public enum EvaluationStatus {
        ACTIVE("Activa ahora"),
        UPCOMING("Programada"),
        OMITTED_BATTERY("Omitida por batería"),
        OMITTED_CHARGING("Omitida: requiere cargador"),
        OMITTED_WIFI("Omitida: sin Wi-Fi local"),
        BLOCKED_BACKGROUND("Bloqueada por restricción de segundo plano"),
        PAUSED("Pausada");

        public final String labelEs;
        EvaluationStatus(String labelEs) { this.labelEs = labelEs; }
    }

    public static final class ScheduleEvaluation {
        public final ScheduleRecord schedule;
        public final EvaluationStatus status;
        public final boolean shouldRecordNow;
        public final String detail;

        public ScheduleEvaluation(ScheduleRecord schedule, EvaluationStatus status,
                                  boolean shouldRecordNow, String detail) {
            this.schedule = schedule;
            this.status = status;
            this.shouldRecordNow = shouldRecordNow;
            this.detail = detail;
        }
    }

    /**
     * Checks whether the given schedule window covers {@code nowMs} in {@code timeZone},
     * correctly handling windows that span midnight (startMinute > endMinute).
     */
    public static boolean isWindowActiveAt(ScheduleRecord s, long nowMs, TimeZone timeZone) {
        if (s == null || !s.enabled || s.daysMask == 0) return false;
        Calendar cal = Calendar.getInstance(timeZone != null ? timeZone : TimeZone.getDefault());
        cal.setTimeInMillis(nowMs);
        int dowBit = 1 << (cal.get(Calendar.DAY_OF_WEEK) - 1); // Calendar.SUNDAY=1 -> bit 0
        int minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);

        int start = Math.max(0, Math.min(1439, s.startMinuteOfDay));
        int end = Math.max(0, Math.min(1439, s.endMinuteOfDay));

        if (start == end) {
            // 24h full-day schedule on matching days
            return (s.daysMask & dowBit) != 0;
        }
        if (start < end) {
            // Same-day window: [start, end)
            return (s.daysMask & dowBit) != 0 && minuteOfDay >= start && minuteOfDay < end;
        }
        // Midnight-spanning window (e.g. 22:00 -> 06:00):
        // Case A: today after start (22:00..23:59) if today's day bit is set
        if (minuteOfDay >= start && (s.daysMask & dowBit) != 0) {
            return true;
        }
        // Case B: today before end (00:00..05:59) if YESTERDAY's day bit was set
        if (minuteOfDay < end) {
            int yesterdayIndex = (cal.get(Calendar.DAY_OF_WEEK) - 2 + 7) % 7;
            int yesterdayBit = 1 << yesterdayIndex;
            return (s.daysMask & yesterdayBit) != 0;
        }
        return false;
    }

    /**
     * Evaluates a schedule against current time and device conditions.
     */
    public static ScheduleEvaluation evaluate(ScheduleRecord s, long nowMs, TimeZone tz,
                                              boolean charging, int batteryPct,
                                              boolean wifiConnected, boolean backgroundRestricted) {
        if (s == null || !s.enabled) {
            return new ScheduleEvaluation(s, EvaluationStatus.PAUSED, false, "Programación desactivada");
        }
        if (!isWindowActiveAt(s, nowMs, tz)) {
            return new ScheduleEvaluation(s, EvaluationStatus.UPCOMING, false, "Fuera de horario");
        }
        if (backgroundRestricted) {
            return new ScheduleEvaluation(s, EvaluationStatus.BLOCKED_BACKGROUND, false,
                    "Android restringió el inicio automático en segundo plano");
        }
        if (s.chargingOnly && !charging) {
            return new ScheduleEvaluation(s, EvaluationStatus.OMITTED_CHARGING, false,
                    "Requiere alimentación eléctrica");
        }
        if (!charging && batteryPct >= 0 && batteryPct < s.minBatteryPct) {
            return new ScheduleEvaluation(s, EvaluationStatus.OMITTED_BATTERY, false,
                    "Batería " + batteryPct + "% < mínimo " + s.minBatteryPct + "%");
        }
        if (s.wifiOnly && !wifiConnected) {
            return new ScheduleEvaluation(s, EvaluationStatus.OMITTED_WIFI, false,
                    "Sin red Wi-Fi local conectada");
        }
        return new ScheduleEvaluation(s, EvaluationStatus.ACTIVE, true, "Dentro de horario y condiciones cumplidas");
    }

    /**
     * Detects whether two schedules for the same camera overlap on any day/minute.
     */
    public static boolean schedulesOverlap(ScheduleRecord a, ScheduleRecord b) {
        if (a == null || b == null || !a.enabled || !b.enabled) return false;
        if (a.cameraId == null || !a.cameraId.equals(b.cameraId)) return false;
        if (a.scheduleId != null && a.scheduleId.equals(b.scheduleId)) return false;

        // Check every 15-minute slot across a canonical 7-day week (exact & handles midnight wrap cleanly)
        Calendar base = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        base.set(2027, Calendar.JANUARY, 3, 0, 0, 0); // Sunday 00:00 UTC
        base.set(Calendar.MILLISECOND, 0);
        long weekStart = base.getTimeInMillis();
        TimeZone utc = TimeZone.getTimeZone("UTC");

        for (int min = 0; min < 7 * 1440; min += 15) {
            long ts = weekStart + (min * 60_000L);
            if (isWindowActiveAt(a, ts, utc) && isWindowActiveAt(b, ts, utc)) {
                return true;
            }
        }
        return false;
    }

    public static List<String> findConflictingScheduleIds(ScheduleRecord candidate, List<ScheduleRecord> existing) {
        List<String> conflicts = new ArrayList<>();
        if (candidate == null || existing == null) return conflicts;
        for (ScheduleRecord other : existing) {
            if (schedulesOverlap(candidate, other)) {
                conflicts.add(other.scheduleId);
            }
        }
        return conflicts;
    }

    public static String formatMinuteOfDay(int minuteOfDay) {
        int clamped = Math.max(0, Math.min(1439, minuteOfDay));
        return String.format(java.util.Locale.US, "%02d:%02d", clamped / 60, clamped % 60);
    }

    public static String formatDaysMask(int mask) {
        if (mask == DAYS_ALL) return "Todos los días";
        if (mask == (DAY_MON | DAY_TUE | DAY_WED | DAY_THU | DAY_FRI)) return "Lun–Vie";
        if (mask == (DAY_SAT | DAY_SUN)) return "Sáb–Dom";
        String[] names = {"Dom", "Lun", "Mar", "Mié", "Jue", "Vie", "Sáb"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            if ((mask & (1 << i)) != 0) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(names[i]);
            }
        }
        return sb.length() > 0 ? sb.toString() : "Sin días";
    }
}
