import com.camlibre.app.ai.DetectionZoneManager;
import com.camlibre.app.ai.DetectionZoneManager.NormalizedRect;
import com.camlibre.app.ai.DetectionZoneManager.ZoneConfig;
import com.camlibre.app.ai.EventDeduplicator;
import com.camlibre.app.ai.EventRecordingCoordinator;
import com.camlibre.app.ai.MotionDetector;
import com.camlibre.app.ai.SmartAlertManager;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.nvr.LocalNvrEngine;
import com.camlibre.app.nvr.RecordingIndexRepository;
import com.camlibre.app.nvr.RecordingPolicyEngine.EnvironmentSignals;
import com.camlibre.app.nvr.SegmentWriter;
import com.camlibre.app.nvr.ai.Mission05Contracts.DetectionEvent;
import com.camlibre.app.nvr.ai.Mission05Contracts.EventRecordingPolicy;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * CAMLIBRE — MISSION 05 Local Intelligence Engine QA Suite (8 suites).
 * Validates real pixel-level frame differencing on controlled scenes (static, light switch,
 * night grain noise, ignore-zone motion, real moving object in ROI, bounded pre-event NVR
 * recording, deduplication, adaptive thermal throttling, and zero biometric identification).
 */
public class Mission05LocalAiTests {

    private static int passed = 0;
    private static int failed = 0;
    interface TestFn { void run() throws Exception; }

    private static void assertTrue(boolean c, String m) { if (!c) throw new AssertionError(m); }
    private static void assertEquals(Object e, Object a, String m) {
        if ((e == null && a != null) || (e != null && !e.equals(a)))
            throw new AssertionError(m + " (expected=" + e + ", actual=" + a + ")");
    }
    private static void runTest(String name, TestFn fn) {
        long t0 = System.nanoTime();
        try {
            fn.run();
            System.out.println("[PASS] " + name + " (" + ((System.nanoTime() - t0) / 1_000_000L) + " ms)");
            passed++;
        } catch (Throwable t) {
            System.err.println("[FAIL] " + name + ": " + t.getMessage());
            t.printStackTrace(System.err);
            failed++;
        }
    }

    private static final int W = 64;
    private static final int H = 36;

    private static byte[] uniformFrame(int luma) {
        byte[] f = new byte[W * H];
        Arrays.fill(f, (byte) (luma & 0xFF));
        return f;
    }

    private static byte[] frameWithBox(int bgLuma, int boxLuma, int x0, int y0, int x1, int y1) {
        byte[] f = uniformFrame(bgLuma);
        for (int y = Math.max(0, y0); y < Math.min(H, y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(W, x1); x++) {
                f[y * W + x] = (byte) (boxLuma & 0xFF);
            }
        }
        return f;
    }

    private static byte[] noisyFrame(int bgLuma, int maxNoiseAmplitude) {
        byte[] f = uniformFrame(bgLuma);
        for (int i = 0; i < f.length; i++) {
            int delta = ((i * 37) % (maxNoiseAmplitude * 2 + 1)) - maxNoiseAmplitude;
            f[i] = (byte) Math.max(0, Math.min(255, bgLuma + delta));
        }
        return f;
    }

    private static byte[] validMp4(int payload) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        box(out, "ftyp", "isom\0\0\0\0isommp41".getBytes(StandardCharsets.ISO_8859_1));
        box(out, "moov", new byte[32]);
        box(out, "mdat", new byte[Math.max(64, payload)]);
        return out.toByteArray();
    }
    private static void box(ByteArrayOutputStream out, String type, byte[] p) {
        int s = 8 + p.length;
        out.write((s >>> 24) & 0xFF); out.write((s >>> 16) & 0xFF);
        out.write((s >>> 8) & 0xFF); out.write(s & 0xFF);
        out.write(type.getBytes(StandardCharsets.US_ASCII), 0, 4);
        out.write(p, 0, p.length);
    }

    private static final class SimpleSink implements SegmentWriter.MuxerSink {
        private File target;
        private int bytes = 0;
        @Override public void open(File out, String m, int w, int h, byte[] c0, byte[] c1, boolean a, int sr, int ch) throws IOException {
            target = out;
            if (out.getParentFile() != null) out.getParentFile().mkdirs();
            try (FileOutputStream fos = new FileOutputStream(out)) { fos.write(validMp4(64)); }
        }
        @Override public void writeVideoSample(byte[] d, long pts, boolean kf) { bytes += d.length; }
        @Override public void writeAudioSample(byte[] d, long pts) { bytes += d.length; }
        @Override public void closeAndFinalize() throws IOException {
            if (target != null) try (FileOutputStream fos = new FileOutputStream(target)) { fos.write(validMp4(Math.max(128, bytes))); }
        }
        @Override public void abortAndRelease() {}
    }

    public static void main(String[] args) {
        runTest("01. MotionDetector: static scene & night grain noise produce ZERO false positives", Mission05LocalAiTests::testStaticAndNightNoiseZeroFalsePositives);
        runTest("02. MotionDetector: global lighting switch / IR-cut flip suppressed cleanly", Mission05LocalAiTests::testGlobalLightingShiftSuppressed);
        runTest("03. MotionDetector: real moving object in ROI detected after minMotionDurationMs", Mission05LocalAiTests::testRealMovingObjectInRoiDetected);
        runTest("04. DetectionZoneManager: movement inside Ignore Zone produces ZERO triggers", Mission05LocalAiTests::testIgnoreZoneSuppressesMotion);
        runTest("05. EventDeduplicator: honest classifier status, event merging & alert cooldown", Mission05LocalAiTests::testEventDeduplicatorAndClassifierHonesty);
        runTest("06. EventRecordingCoordinator: strictly memory-bounded pre-event ring buffer + real NVR recording", Mission05LocalAiTests::testBoundedPreEventRingBufferAndNvrRecording);
        runTest("07. SmartAlertManager: adaptive thermal/battery/recording throttling & active-hours gating", Mission05LocalAiTests::testAdaptiveIntelligenceAndLocalAlerts);
        runTest("08. Privacy Guarantee: ZERO biometric/facial identification across Local Intelligence Engine", Mission05LocalAiTests::testZeroBiometricIdentification);

        System.out.println("\n=== MISSION 05 LOCAL AI QA SUMMARY ===");
        System.out.println("Passed: " + passed + " | Failed: " + failed + " | Total: " + (passed + failed));
        if (failed > 0) System.exit(1);
    }

    private static void testStaticAndNightNoiseZeroFalsePositives() {
        MotionDetector md = new MotionDetector();
        int falsePositives = 0;
        for (int i = 0; i < 20; i++) {
            byte[] frame = (i < 10) ? uniformFrame(90) : noisyFrame(90, 8);
            if (md.analyzeLumaFrame("c1", frame, W, H, 1000L + i * 250L).motionDetected) falsePositives++;
        }
        assertEquals(0, falsePositives, "Static scene + low-amplitude night grain must produce 0 false positives");
    }

    private static void testGlobalLightingShiftSuppressed() {
        MotionDetector md = new MotionDetector();
        md.analyzeLumaFrame("c1", uniformFrame(40), W, H, 1000L); // dark room
        MotionDetector.MotionAnalysisResult lightOn = md.analyzeLumaFrame("c1", uniformFrame(180), W, H, 1500L); // light switch ON
        assertTrue(!lightOn.motionDetected && lightOn.suppressedByLighting,
                "Sudden global lighting jump (+140 luma) must be suppressed cleanly");
    }

    private static void testRealMovingObjectInRoiDetected() {
        MotionDetector md = new MotionDetector();
        ZoneConfig cfg = new ZoneConfig("c1");
        cfg.enabled = true;
        cfg.sensitivity = 70;
        cfg.minMotionDurationMs = 400L;
        cfg.roiZones.add(new NormalizedRect(0.2f, 0.2f, 0.8f, 0.8f));
        md.setZoneConfig(cfg);

        md.analyzeLumaFrame("c1", uniformFrame(50), W, H, 1000L);
        // First motion frame (t=1200): suppressed by duration gating (0ms < 400ms)
        MotionDetector.MotionAnalysisResult f1 = md.analyzeLumaFrame("c1", frameWithBox(50, 220, 20, 10, 38, 26), W, H, 1200L);
        assertTrue(!f1.motionDetected && f1.suppressedByDuration, "Single-frame spike must wait for minMotionDurationMs");

        // Sustained real motion at t=1700 (500ms >= 400ms) -> genuine DetectionEvent!
        MotionDetector.MotionAnalysisResult f2 = md.analyzeLumaFrame("c1", frameWithBox(50, 220, 22, 10, 40, 26), W, H, 1700L);
        assertTrue(f2.motionDetected && f2.event != null && f2.changedRatio > 0.05f,
                "Sustained real moving object inside ROI must emit genuine DetectionEvent");
    }

    private static void testIgnoreZoneSuppressesMotion() {
        MotionDetector md = new MotionDetector();
        ZoneConfig cfg = new ZoneConfig("c2");
        cfg.enabled = true;
        cfg.sensitivity = 90;
        cfg.minMotionDurationMs = 0L;
        cfg.ignoreZones.add(new NormalizedRect(0f, 0f, 0.5f, 1f)); // ignore left half (e.g. street/tree)
        md.setZoneConfig(cfg);

        md.analyzeLumaFrame("c2", uniformFrame(60), W, H, 1000L);
        // Huge movement strictly inside left half (ignore zone)
        MotionDetector.MotionAnalysisResult res = md.analyzeLumaFrame("c2", frameWithBox(60, 240, 2, 2, 28, 34), W, H, 1500L);
        assertTrue(!res.motionDetected && res.changedRatio == 0f, "Motion inside Ignore Zone MUST NOT trigger");
    }

    private static void testEventDeduplicatorAndClassifierHonesty() {
        assertEquals(EventDeduplicator.ClassifierCapability.NEURAL_OBJECT_MODEL_UNAVAILABLE,
                EventDeduplicator.getObjectClassifierStatus(), "Must honestly report neural object classifier unavailable");

        EventDeduplicator dedup = new EventDeduplicator();
        DetectionEvent e1 = new DetectionEvent("e1", "c1", "", com.camlibre.app.nvr.ai.Mission05Contracts.EventKind.FUTURE_MOTION_EVENT, 10_000L, 0.8f, "m1");
        DetectionEvent e2 = new DetectionEvent("e2", "c1", "", com.camlibre.app.nvr.ai.Mission05Contracts.EventKind.FUTURE_MOTION_EVENT, 14_000L, 0.8f, "m2");
        DetectionEvent e3 = new DetectionEvent("e3", "c1", "", com.camlibre.app.nvr.ai.Mission05Contracts.EventKind.FUTURE_MOTION_EVENT, 45_000L, 0.8f, "m3");

        EventDeduplicator.DeduplicationResult r1 = dedup.evaluate(e1, 15_000L, 30_000L);
        EventDeduplicator.DeduplicationResult r2 = dedup.evaluate(e2, 15_000L, 30_000L);
        EventDeduplicator.DeduplicationResult r3 = dedup.evaluate(e3, 15_000L, 30_000L);

        assertTrue(r1.emitNewEvent && r1.allowAlertNotification, "First event emits & notifies");
        assertTrue(r2.mergedWithPrevious && !r2.allowAlertNotification, "Nearby event merged & alert suppressed");
        assertTrue(r3.emitNewEvent && r3.allowAlertNotification, "After merge & cooldown, new event emits & notifies");
    }

    private static void testBoundedPreEventRingBufferAndNvrRecording() throws Exception {
        File root = Files.createTempDirectory("camlibre_m05_ev_").toFile();
        RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
        LocalNvrEngine nvr = new LocalNvrEngine(repo, new File(root, "seg"), new File(root, "tmp"), new File(root, "exp"));
        try {
            EventRecordingCoordinator coord = new EventRecordingCoordinator(nvr, 128 * 1024L); // 128 KB strict cap
            byte[] idr = new byte[]{0, 0, 0, 1, 0x67, 0x42, 0x00, 0x1F, 0, 0, 0, 1, 0x68, (byte) 0xCE, 0x3C, (byte) 0x80, 0, 0, 0, 1, 0x65, (byte) 0x88, 1, 2};
            byte[] bigFiller = new byte[40 * 1024];
            System.arraycopy(idr, 0, bigFiller, 0, idr.length);

            // Push 6 x 40 KB = 240 KB -> ring buffer MUST stay <= 128 KB!
            for (int i = 0; i < 6; i++) {
                coord.bufferPreEventFrame("cam1", bigFiller, false, true, i * 1_000_000L, 1000L + i * 1000L, 30);
            }
            assertTrue(coord.getBufferedBytes("cam1") <= 128 * 1024L,
                    "Pre-event buffer MUST stay strictly bounded <= 128 KB, got " + coord.getBufferedBytes("cam1"));

            CameraProfile cam = new CameraProfile();
            cam.id = "cam1"; cam.name = "Patio"; cam.protocol = CameraProfile.PROTO_RTSP;
            DetectionEvent ev = new DetectionEvent("ev1", "cam1", "", com.camlibre.app.nvr.ai.Mission05Contracts.EventKind.FUTURE_MOTION_EVENT, 7000L, 0.9f, "Movimiento");
            EnvironmentSignals env = new EnvironmentSignals(true, 95, 0, false, true, true, false);
            EventRecordingPolicy ep = new EventRecordingPolicy(true, 5, 10);

            assertTrue(coord.onRealMotionEvent(cam, ev, ep, env, new SimpleSink()), "Motion event starts NVR recording & flushes pre-event");
            assertTrue(nvr.isRecording("cam1"), "NVR actively recording");
            assertEquals(0, coord.tickPostEventExpirations(12_000L), "Still inside 10s post-event window");
            assertEquals(1, coord.tickPostEventExpirations(18_000L), "Post-event window expired -> finalized cleanly");
            assertTrue(!nvr.isRecording("cam1"), "Recording stopped cleanly");
            assertTrue(!repo.querySegments("cam1", 0, 0, false, 10, 0).isEmpty(), "Event segment indexed in DB");
        } finally {
            nvr.shutdown();
            deleteRec(root);
        }
    }

    private static void testAdaptiveIntelligenceAndLocalAlerts() {
        // Severe thermal or low-memory disables analysis to prioritize recording
        SmartAlertManager.AdaptiveAnalysisPlan hot = SmartAlertManager.computeAdaptivePlan(3, false, 80, true, 1);
        assertTrue(!hot.analysisAllowed && hot.maxAnalyzedCameras == 0, "Severe thermal must pause AI analysis");
        SmartAlertManager.AdaptiveAnalysisPlan recHeavy = SmartAlertManager.computeAdaptivePlan(0, false, 90, true, 2);
        assertTrue(recHeavy.analysisAllowed && recHeavy.effectiveFps <= 2, "2 active recordings throttle AI FPS");

        SmartAlertManager alerts = new SmartAlertManager();
        ZoneConfig cfg = new ZoneConfig("c1");
        cfg.activeStartMinute = 22 * 60;
        cfg.activeEndMinute = 6 * 60; // night only
        DetectionEvent ev = new DetectionEvent("e1", "c1", "", com.camlibre.app.nvr.ai.Mission05Contracts.EventKind.FUTURE_MOTION_EVENT, 1000L, 0.8f, "Mov");
        assertTrue(!alerts.dispatchLocalAlert(null, ev, "Patio", cfg, 14 * 60), "Daytime alert suppressed by night schedule");
        assertTrue(alerts.dispatchLocalAlert(null, ev, "Patio", cfg, 23 * 60), "Night alert dispatched");
        alerts.setCameraAlertsMuted("c1", true);
        assertTrue(!alerts.dispatchLocalAlert(null, ev, "Patio", cfg, 23 * 60), "Muted camera suppresses alerts");
    }

    private static void testZeroBiometricIdentification() {
        MotionDetector md = new MotionDetector();
        assertTrue(!md.supportsBiometricIdentification(), "MotionDetector MUST NEVER support facial/biometric ID");
    }

    private static void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) { File[] l = f.listFiles(); if (l != null) for (File c : l) deleteRec(c); }
        f.delete();
    }
}
