package com.camlibre.app.resources;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;

import java.util.Locale;

/**
 * Device Capability Profiler (Fase E1 & Fase R).
 * Measures real device hardware, MediaCodec decoders, memory, thermal, battery,
 * connectivity, and display traits using official Android APIs.
 *
 * Key engineering rules:
 * - Never classifies solely by brand, model, or RAM.
 * - Never assumes MediaCodec.getMaxSupportedInstances() guarantees that many real live streams.
 * - Supports immutable DeviceSnapshot construction for deterministic JVM/unit testing.
 */
public final class DeviceCapabilityProfiler {

    public enum PerformanceTier {
        LIMITED("Limitado", 1),
        STANDARD("Estándar", 4),
        ADVANCED("Avanzado", 9),
        HIGH_PERFORMANCE("Alto rendimiento", 16);

        public final String label;
        /** Upper evaluation target — NOT a hard guarantee. */
        public final int maxEvaluationStreams;

        PerformanceTier(String label, int maxEvaluationStreams) {
            this.label = label;
            this.maxEvaluationStreams = maxEvaluationStreams;
        }

        public PerformanceTier downgradeOneStep() {
            if (this == HIGH_PERFORMANCE) return ADVANCED;
            if (this == ADVANCED) return STANDARD;
            return LIMITED;
        }
    }

    public static final class DeviceSnapshot {
        public final long totalRamMb;
        public final long availableRamMb;
        public final int memoryClassMb;
        public final boolean lowMemory;
        public final int cpuCores;
        public final boolean hasHardwareH264;
        public final boolean hasHardwareH265;
        public final int declaredH264Instances;
        public final int declaredH265Instances;
        public final int maxSupportedWidth;
        public final int maxSupportedHeight;
        public final int thermalStatus; // 0=NONE, 1=LIGHT, 2=MODERATE, 3=SEVERE, 4+=CRITICAL
        public final int batteryPercent;
        public final boolean charging;
        public final boolean powerSaveMode;
        public final boolean unmeteredLocalNetwork;
        public final int screenWidthDp;
        public final int screenHeightDp;
        public final String deviceModel;
        public final int androidSdkInt;

        public DeviceSnapshot(long totalRamMb, long availableRamMb, int memoryClassMb, boolean lowMemory,
                              int cpuCores, boolean hasHardwareH264, boolean hasHardwareH265,
                              int declaredH264Instances, int declaredH265Instances,
                              int maxSupportedWidth, int maxSupportedHeight,
                              int thermalStatus, int batteryPercent, boolean charging,
                              boolean powerSaveMode, boolean unmeteredLocalNetwork,
                              int screenWidthDp, int screenHeightDp,
                              String deviceModel, int androidSdkInt) {
            this.totalRamMb = Math.max(0L, totalRamMb);
            this.availableRamMb = Math.max(0L, availableRamMb);
            this.memoryClassMb = Math.max(16, memoryClassMb);
            this.lowMemory = lowMemory;
            this.cpuCores = Math.max(1, cpuCores);
            this.hasHardwareH264 = hasHardwareH264;
            this.hasHardwareH265 = hasHardwareH265;
            this.declaredH264Instances = Math.max(0, declaredH264Instances);
            this.declaredH265Instances = Math.max(0, declaredH265Instances);
            this.maxSupportedWidth = Math.max(0, maxSupportedWidth);
            this.maxSupportedHeight = Math.max(0, maxSupportedHeight);
            this.thermalStatus = Math.max(0, thermalStatus);
            this.batteryPercent = Math.max(-1, Math.min(100, batteryPercent));
            this.charging = charging;
            this.powerSaveMode = powerSaveMode;
            this.unmeteredLocalNetwork = unmeteredLocalNetwork;
            this.screenWidthDp = Math.max(0, screenWidthDp);
            this.screenHeightDp = Math.max(0, screenHeightDp);
            this.deviceModel = deviceModel != null ? deviceModel : "Unknown";
            this.androidSdkInt = androidSdkInt;
        }

        /**
         * Conservative effective hardware decoder estimate: discounts declared codec max instances
         * because Android vendors frequently over-report concurrent decoder capability.
         */
        public int computeConservativeHardwareDecoderCap() {
            if (!hasHardwareH264 && !hasHardwareH265) return 1;
            int raw = Math.max(declaredH264Instances, declaredH265Instances);
            if (raw <= 0) return 2;
            // Conservative 60% discount capped to practical device ceiling
            int discounted = Math.max(1, (int) Math.floor(raw * 0.6));
            return Math.min(12, discounted);
        }

        public String toSanitizedSummary(PerformanceTier tier) {
            return String.format(Locale.US,
                    "Modelo: %s (Android API %d)\n"
                            + "Clasificación orientativa: %s\n"
                            + "RAM: %d MB disp. / %d MB total (memClass=%d MB, lowMem=%s)\n"
                            + "CPU: %d núcleos | Pantalla: %dx%d dp\n"
                            + "Decodificadores HW: H.264=%s (decl=%d), H.265=%s (decl=%d), maxRes=%dx%d\n"
                            + "Energía/Térmica: batería=%d%%, cargando=%s, ahorro=%s, térmico=%d\n"
                            + "Red LAN sin medición: %s",
                    deviceModel, androidSdkInt, tier.name(),
                    availableRamMb, totalRamMb, memoryClassMb, lowMemory,
                    cpuCores, screenWidthDp, screenHeightDp,
                    hasHardwareH264, declaredH264Instances, hasHardwareH265, declaredH265Instances,
                    maxSupportedWidth, maxSupportedHeight,
                    batteryPercent, charging, powerSaveMode, thermalStatus,
                    unmeteredLocalNetwork);
        }
    }

    private DeviceCapabilityProfiler() {}

    /**
     * Dynamically classifies device capabilities from real multi-factor metrics
     * (RAM + available RAM + CPU cores + HW decoders + memory class + thermal/lowMem state).
     */
    public static PerformanceTier classify(DeviceSnapshot s) {
        if (s == null) return PerformanceTier.LIMITED;
        if (s.lowMemory || s.availableRamMb < 450 || s.totalRamMb < 2200 || !s.hasHardwareH264 || s.cpuCores < 4) {
            return PerformanceTier.LIMITED;
        }
        int conservativeDecoders = s.computeConservativeHardwareDecoderCap();
        int score = 0;
        if (s.totalRamMb >= 7500 && s.availableRamMb >= 2200) score += 3;
        else if (s.totalRamMb >= 5500 && s.availableRamMb >= 1400) score += 2;
        else if (s.totalRamMb >= 3500 && s.availableRamMb >= 800) score += 1;

        if (s.cpuCores >= 8) score += 2;
        else if (s.cpuCores >= 6) score += 1;

        if (s.hasHardwareH264 && s.hasHardwareH265) score += 2;
        else if (s.hasHardwareH264) score += 1;

        if (conservativeDecoders >= 8) score += 3;
        else if (conservativeDecoders >= 4) score += 2;
        else if (conservativeDecoders >= 2) score += 1;

        if (s.memoryClassMb >= 256) score += 1;

        PerformanceTier base;
        if (score >= 10 && conservativeDecoders >= 8) base = PerformanceTier.HIGH_PERFORMANCE;
        else if (score >= 7 && conservativeDecoders >= 4) base = PerformanceTier.ADVANCED;
        else if (score >= 4 && conservativeDecoders >= 2) base = PerformanceTier.STANDARD;
        else base = PerformanceTier.LIMITED;

        // Thermal or power-save downgrade
        if (s.thermalStatus >= 3 || s.powerSaveMode) {
            base = base.downgradeOneStep();
        }
        return base;
    }

    /**
     * Collects live device metrics via official Android APIs (never requires invasive permissions).
     */
    public static DeviceSnapshot profileDevice(Context context) {
        long totalRamMb = 0;
        long availRamMb = 0;
        int memClass = 64;
        boolean lowMem = false;
        if (context != null) {
            try {
                ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null) {
                    ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                    am.getMemoryInfo(mi);
                    totalRamMb = mi.totalMem / (1024L * 1024L);
                    availRamMb = mi.availMem / (1024L * 1024L);
                    lowMem = mi.lowMemory;
                    memClass = am.getMemoryClass();
                }
            } catch (Throwable ignored) {}
        }

        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());

        boolean hwH264 = false;
        boolean hwH265 = false;
        int inst264 = 0;
        int inst265 = 0;
        int maxW = 0;
        int maxH = 0;
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info.isEncoder()) continue;
                boolean isHardware = isHardwareCodec(info);
                for (String type : info.getSupportedTypes()) {
                    String lower = type.toLowerCase(Locale.US);
                    if ("video/avc".equals(lower) || "video/hevc".equals(lower)) {
                        MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(type);
                        int maxInst = caps.getMaxSupportedInstances();
                        MediaCodecInfo.VideoCapabilities vc = caps.getVideoCapabilities();
                        if (vc != null) {
                            maxW = Math.max(maxW, vc.getSupportedWidths().getUpper());
                            maxH = Math.max(maxH, vc.getSupportedHeights().getUpper());
                        }
                        if ("video/avc".equals(lower) && isHardware) {
                            hwH264 = true;
                            inst264 = Math.max(inst264, maxInst);
                        } else if ("video/hevc".equals(lower) && isHardware) {
                            hwH265 = true;
                            inst265 = Math.max(inst265, maxInst);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}

        int thermal = 0;
        boolean powerSave = false;
        int batteryPct = -1;
        boolean charging = false;
        boolean unmetered = true;
        int swDp = 0;
        int shDp = 0;

        if (context != null) {
            try {
                PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    powerSave = pm.isPowerSaveMode();
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        thermal = pm.getCurrentThermalStatus();
                    }
                }
            } catch (Throwable ignored) {}

            try {
                Intent bat = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (bat != null) {
                    int lvl = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                    int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                    if (lvl >= 0 && scale > 0) batteryPct = (lvl * 100) / scale;
                    int st = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                    charging = (st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL);
                }
            } catch (Throwable ignored) {}

            try {
                ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) {
                    Network active = cm.getActiveNetwork();
                    NetworkCapabilities nc = active != null ? cm.getNetworkCapabilities(active) : null;
                    if (nc != null) {
                        unmetered = nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                                || nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                                || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
                    }
                }
            } catch (Throwable ignored) {}

            try {
                Configuration cfg = context.getResources().getConfiguration();
                swDp = cfg.screenWidthDp;
                shDp = cfg.screenHeightDp;
            } catch (Throwable ignored) {}
        }

        String model = (Build.MANUFACTURER != null ? Build.MANUFACTURER + " " : "")
                + (Build.MODEL != null ? Build.MODEL : "Android");
        return new DeviceSnapshot(totalRamMb, availRamMb, memClass, lowMem, cores,
                hwH264, hwH265, inst264, inst265, maxW, maxH,
                thermal, batteryPct, charging, powerSave, unmetered,
                swDp, shDp, model.trim(), Build.VERSION.SDK_INT);
    }

    private static boolean isHardwareCodec(MediaCodecInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isHardwareAccelerated();
        }
        String n = info.getName().toLowerCase(Locale.US);
        return !n.startsWith("omx.google.") && !n.startsWith("c2.android.") && !n.contains(".sw.");
    }
}
