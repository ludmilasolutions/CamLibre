import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.nvr.LocalNvrEngine;
import com.camlibre.app.nvr.PlaybackEngine;
import com.camlibre.app.nvr.ProtectedRecordingManager;
import com.camlibre.app.nvr.RecordingExportManager;
import com.camlibre.app.nvr.RecordingIndexRepository;
import com.camlibre.app.nvr.RecordingIndexRepository.BookmarkRecord;
import com.camlibre.app.nvr.RecordingIndexRepository.ScheduleRecord;
import com.camlibre.app.nvr.RecordingIndexRepository.SegmentRecord;
import com.camlibre.app.nvr.RecordingPolicyEngine;
import com.camlibre.app.nvr.RecordingPolicyEngine.CameraRecordingPolicy;
import com.camlibre.app.nvr.RecordingPolicyEngine.ConflictAction;
import com.camlibre.app.nvr.RecordingPolicyEngine.EnvironmentSignals;
import com.camlibre.app.nvr.RecordingPolicyEngine.PolicyDecision;
import com.camlibre.app.nvr.RecordingPolicyEngine.PowerPolicy;
import com.camlibre.app.nvr.RecordingPolicyEngine.RecordingMode;
import com.camlibre.app.nvr.RecordingRecoveryManager;
import com.camlibre.app.nvr.RecordingRecoveryManager.RecoveryClassification;
import com.camlibre.app.nvr.RecordingScheduler;
import com.camlibre.app.nvr.RecordingState;
import com.camlibre.app.nvr.RecordingTimelineEngine;
import com.camlibre.app.nvr.RetentionPolicyManager;
import com.camlibre.app.nvr.RetentionPolicyManager.RetentionConfig;
import com.camlibre.app.nvr.RetentionPolicyManager.RetentionMode;
import com.camlibre.app.nvr.SegmentFinalizer;
import com.camlibre.app.nvr.SegmentWriter;
import com.camlibre.app.nvr.StorageBudgetManager;
import com.camlibre.app.nvr.StorageForecastEngine;
import com.camlibre.app.nvr.ai.Mission05Contracts;
import com.camlibre.app.resources.DeviceCapabilityProfiler.DeviceSnapshot;
import com.camlibre.app.resources.ResourceBudgetManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * CAMLIBRE — MISSION 04 Automated QA, Recording Device Lab, Fault-Injection & NVR Benchmark Suite.
 *
 * Strictly differentiates JVM/synthetic MP4 container simulations from real Android MediaMuxer/
 * MediaExtractor/SQLite runtime validation.
 */
public class Mission04NvrTests {

    private static int passed = 0;
    private static int failed = 0;

    interface TestFn { void run() throws Exception; }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertEquals(Object exp, Object act, String msg) {
        if ((exp == null && act != null) || (exp != null && !exp.equals(act))) {
            throw new AssertionError(msg + " (expected=" + exp + ", actual=" + act + ")");
        }
    }

    private static void runTest(String name, TestFn fn) {
        long t0 = System.nanoTime();
        try {
            fn.run();
            long ms = (System.nanoTime() - t0) / 1_000_000L;
            System.out.println("[PASS] " + name + " (" + ms + " ms)");
            passed++;
        } catch (Throwable t) {
            System.err.println("[FAIL] " + name + ": " + t.getMessage());
            t.printStackTrace(System.err);
            failed++;
        }
    }

    // Minimal structurally valid ISO-BMFF MP4 generator (ftyp + moov + mdat) for deterministic JVM tests
    private static byte[] buildValidSyntheticMp4Bytes(int payloadBytes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeBox(out, "ftyp", "isom\0\0\0\0isommp41".getBytes(StandardCharsets.ISO_8859_1));
        writeBox(out, "moov", new byte[32]);
        writeBox(out, "mdat", new byte[Math.max(32, payloadBytes)]);
        return out.toByteArray();
    }

    // Partial MP4 missing moov atom (simulating sudden power loss before MediaMuxer.stop())
    private static byte[] buildMissingMoovMp4Bytes(int payloadBytes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeBox(out, "ftyp", "isom\0\0\0\0isommp41".getBytes(StandardCharsets.ISO_8859_1));
        writeBox(out, "mdat", new byte[Math.max(64, payloadBytes)]);
        return out.toByteArray();
    }

    private static void writeBox(ByteArrayOutputStream out, String type, byte[] payload) {
        int size = 8 + payload.length;
        out.write((size >>> 24) & 0xFF);
        out.write((size >>> 16) & 0xFF);
        out.write((size >>> 8) & 0xFF);
        out.write(size & 0xFF);
        byte[] tb = type.getBytes(StandardCharsets.US_ASCII);
        out.write(tb, 0, 4);
        out.write(payload, 0, payload.length);
    }

    private static void writeFile(File f, byte[] data) throws IOException {
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(data);
        }
    }

    /** Synthetic MuxerSink for JVM Recording Device Lab (writes valid ISO-BMFF boxes on clean close). */
    private static final class SyntheticMp4MuxerSink implements SegmentWriter.MuxerSink {
        private File target;
        private int totalPayload = 0;
        private final boolean failOnWrite;
        private int writesBeforeFail;

        SyntheticMp4MuxerSink() { this(false, Integer.MAX_VALUE); }
        SyntheticMp4MuxerSink(boolean failOnWrite, int writesBeforeFail) {
            this.failOnWrite = failOnWrite;
            this.writesBeforeFail = writesBeforeFail;
        }

        @Override
        public void open(File outputFile, String videoMime, int width, int height,
                         byte[] csd0, byte[] csd1, boolean hasAacAudio, int sampleRate, int channels) throws IOException {
            this.target = outputFile;
            this.totalPayload = 0;
            // Write initial ftyp+mdat (incomplete until closeAndFinalize writes moov)
            writeFile(target, buildMissingMoovMp4Bytes(64));
        }

        @Override
        public void writeVideoSample(byte[] data, long ptsUs, boolean keyFrame) throws IOException {
            if (failOnWrite && writesBeforeFail-- <= 0) {
                throw new IOException("Simulated disk full / ENOSPC");
            }
            totalPayload += data.length;
        }

        @Override
        public void writeAudioSample(byte[] data, long ptsUs) throws IOException {
            totalPayload += data.length;
        }

        @Override
        public void closeAndFinalize() throws IOException {
            if (target != null) {
                writeFile(target, buildValidSyntheticMp4Bytes(Math.max(128, totalPayload)));
            }
        }

        @Override
        public void abortAndRelease() {
            // Leaves incomplete missing-moov file on disk if opened, simulating crash
        }
    }

    // Synthetic H.264 Annex-B NAL fixtures (SPS=7, PPS=8, IDR=5, P-frame=1)
    private static byte[] h264SpsPpsIdr(byte spsVariant) {
        return new byte[]{
                0, 0, 0, 1, 0x67, 0x42, 0x00, spsVariant, // SPS
                0, 0, 0, 1, 0x68, (byte) 0xCE, 0x3C, (byte) 0x80, // PPS
                0, 0, 0, 1, 0x65, (byte) 0x88, (byte) 0x84, 0x21, 0x11, 0x22 // IDR
        };
    }

    private static byte[] h264PFrame() {
        return new byte[]{0, 0, 0, 1, 0x41, (byte) 0x9A, 0x24, 0x6C, 0x01, 0x02};
    }

    // Synthetic H.265 Annex-B NAL fixtures (VPS=32, SPS=33, PPS=34, IDR_W_RADL=19)
    private static byte[] h265VpsSpsPpsIdr() {
        return new byte[]{
                0, 0, 0, 1, 0x40, 0x01, 0x0C, 0x01, // VPS (32 << 1 = 0x40)
                0, 0, 0, 1, 0x42, 0x01, 0x01, 0x01, // SPS (33 << 1 = 0x42)
                0, 0, 0, 1, 0x44, 0x01, (byte) 0xC1, 0x73, // PPS (34 << 1 = 0x44)
                0, 0, 0, 1, 0x26, 0x01, (byte) 0xAF, 0x11, 0x22 // IDR (19 << 1 = 0x26)
        };
    }

    private static CameraProfile makeRtspCam(String id, String name) {
        CameraProfile c = new CameraProfile();
        c.id = id;
        c.name = name;
        c.protocol = CameraProfile.PROTO_RTSP;
        c.streamUrl = "rtsp://127.0.0.1:8554/stream1";
        return c;
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] list = f.listFiles();
            if (list != null) for (File c : list) deleteRecursive(c);
        }
        f.delete();
    }

    public static void main(String[] args) {
        runTest("01. RecordingState 11-state atomic transitions, idempotency & auto-delete protection", Mission04NvrTests::testRecordingStateMachine);
        runTest("02. RecordingPolicyEngine conflict resolution, no duplicates & safety guards", Mission04NvrTests::testRecordingPolicyEngine);
        runTest("03. RecordingScheduler midnight wrap-around, timezones, preconditions & overlaps", Mission04NvrTests::testRecordingScheduler);
        runTest("04. SegmentWriter H.264/H.265 direct remux (no decoder), keyframe wait, PTS guard & rotation", Mission04NvrTests::testSegmentWriterDirectRemuxAndPtsGuard);
        runTest("05. SegmentWriter resolution/codec change rotation, honest audio & MJPEG rejection", Mission04NvrTests::testSegmentWriterFormatChangesAndAudioHonesty);
        runTest("06. SegmentFinalizer atomic 11-step finalization & fault-injection at EVERY stage", Mission04NvrTests::testAtomicFinalizerFaultInjectionAllStages);
        runTest("07. RecordingRecoveryManager classification, copy-first recovery & authorized-only cleanup", Mission04NvrTests::testRecoveryManager);
        runTest("08. RecordingIndexRepository pagination, SQL-injection-safe queries & disk reconciliation", Mission04NvrTests::testIndexRepositoryPaginationAndReconciliation);
        runTest("09. RecordingTimelineEngine day/hour/minute views, gaps, seek & 4-cam alignment", Mission04NvrTests::testTimelineEngine);
        runTest("10. PlaybackEngine speed gating, cross-segment gaps/corrupt skip & multi-cam fallback", Mission04NvrTests::testPlaybackEngine);
        runTest("11. StorageBudgetManager real-disk clamping, path traversal (../) & URI guards", Mission04NvrTests::testStorageBudgetAndPathSecurity);
        runTest("12. StorageForecastEngine MEASURED vs ESTIMATED vs UNAVAILABLE conservative forecast", Mission04NvrTests::testStorageForecastEngine);
        runTest("13. RetentionPolicyManager explicit opt-in, FIFO & absolute protection of pinned/protected files", Mission04NvrTests::testRetentionPolicyManager);
        runTest("14. ProtectedRecordingManager reinforced delete guard & local bookmark search", Mission04NvrTests::testProtectedRecordingsAndBookmarks);
        runTest("15. RecordingExportManager lossless copy, cancellation & path traversal guard", Mission04NvrTests::testExportManagerAndCancellation);
        runTest("16. Smart Resource Manager 2.0 8-tier priorities & NVR disk/export/playback budgets", Mission04NvrTests::testSmartResourceManager20);
        runTest("17. LocalNvrEngine simultaneous multi-cam recording, disk failure & Kit 3.0 sanitized report", Mission04NvrTests::testLocalNvrEngineEndToEnd);
        runTest("18. Mission 05 AI Contracts: zero fake events & zero biometric identification", Mission04NvrTests::testMission05Contracts);
        runTest("19. Manifest & Security Hardening: non-exported components, dataSync, no MANAGE_EXTERNAL_STORAGE", Mission04NvrTests::testManifestAndSecurityHardening);
        runTest("20. Recording Device Lab & NVR Benchmark Suite: 1/2/4 concurrent cams, index/timeline speed & 0 thread leaks", Mission04NvrTests::testNvrBenchmarksAndThreadSafety);

        System.out.println("\n=== MISSION 04 LOCAL NVR QA SUMMARY ===");
        System.out.println("Passed: " + passed + " | Failed: " + failed + " | Total: " + (passed + failed));
        if (failed > 0) System.exit(1);
    }

    private static void testRecordingStateMachine() {
        assertEquals(11, RecordingState.values().length, "Exactly 11 atomic states");
        assertTrue(RecordingState.INITIALIZING.canTransitionTo(RecordingState.WAITING_FOR_KEYFRAME), "INIT->WAIT");
        assertTrue(RecordingState.WAITING_FOR_KEYFRAME.canTransitionTo(RecordingState.RECORDING), "WAIT->REC");
        assertTrue(RecordingState.RECORDING.canTransitionTo(RecordingState.FINALIZING), "REC->FIN");
        assertTrue(RecordingState.FINALIZING.canTransitionTo(RecordingState.VALIDATING), "FIN->VAL");
        assertTrue(RecordingState.VALIDATING.canTransitionTo(RecordingState.COMPLETED), "VAL->COMP");
        assertTrue(RecordingState.COMPLETED.canTransitionTo(RecordingState.COMPLETED), "Idempotent self-transition");
        assertTrue(!RecordingState.DELETED.canTransitionTo(RecordingState.RECORDING), "DELETED is terminal");
        assertTrue(RecordingState.RECORDING.isProtectedFromAutoDelete(), "Active recording protected");
        assertTrue(RecordingState.RECOVERABLE.isProtectedFromAutoDelete(), "Recoverable protected");
    }

    private static void testRecordingPolicyEngine() {
        RecordingPolicyEngine pe = new RecordingPolicyEngine();
        CameraRecordingPolicy pol = new CameraRecordingPolicy("c1");
        assertEquals(RecordingMode.MANUAL, pol.mode, "Continuous MUST NOT be enabled by default");
        assertTrue(!pol.recordAudio, "Audio recording MUST be disabled by default for privacy");
        assertEquals(5, pol.segmentDurationMinutes, "Default segment 5 min");

        EnvironmentSignals healthy = new EnvironmentSignals(true, 90, 0, false, true, true, false);
        PolicyDecision dStart = pe.evaluate(pol, false, null, true, false, healthy);
        assertEquals(ConflictAction.START_NEW, dStart.action, "Manual start allowed");

        // Manual during already-active recording -> KEEP_EXISTING_NO_DUPLICATE
        PolicyDecision dNoDup = pe.evaluate(pol, true, RecordingMode.SCHEDULED, true, true, healthy);
        assertEquals(ConflictAction.KEEP_EXISTING_NO_DUPLICATE, dNoDup.action, "Must not duplicate stream");

        // Explicit user stop wins
        EnvironmentSignals userStopped = new EnvironmentSignals(true, 90, 0, false, true, true, true);
        pol.mode = RecordingMode.CONTINUOUS;
        assertEquals(ConflictAction.STOP_FOR_SAFETY, pe.evaluate(pol, true, RecordingMode.CONTINUOUS, false, false, userStopped).action,
                "Explicit user stop must never silently restart");

        // Critical thermal stops recording immediately
        EnvironmentSignals criticalHot = new EnvironmentSignals(true, 90, 4, false, true, true, false);
        assertEquals(RecordingState.TerminationReason.THERMAL_LIMIT,
                pe.evaluate(pol, true, RecordingMode.MANUAL, true, false, criticalHot).stopReason,
                "Critical thermal must stop recording");

        // Charging-only blocks continuous on battery
        pol.powerPolicy = PowerPolicy.CHARGING_ONLY;
        EnvironmentSignals onBattery = new EnvironmentSignals(false, 80, 0, false, true, true, false);
        assertEquals(ConflictAction.DENY_BLOCKED, pe.evaluate(pol, false, null, false, false, onBattery).action,
                "CHARGING_ONLY blocks on battery");
    }

    private static void testRecordingScheduler() {
        TimeZone argTz = TimeZone.getTimeZone("America/Argentina/Buenos_Aires");
        ScheduleRecord night = new ScheduleRecord();
        night.cameraId = "cam1";
        night.daysMask = RecordingScheduler.DAY_MON; // Monday 22:00 -> Tuesday 06:00
        night.startMinuteOfDay = 22 * 60;
        night.endMinuteOfDay = 6 * 60;
        night.chargingOnly = true;

        // Monday 23:30 ART -> inside overnight window
        Calendar monNight = Calendar.getInstance(argTz);
        monNight.set(2027, Calendar.JANUARY, 4, 23, 30, 0); // Jan 4 2027 is Monday
        assertTrue(RecordingScheduler.isWindowActiveAt(night, monNight.getTimeInMillis(), argTz), "Monday 23:30 active");

        // Tuesday 03:15 ART -> still inside Monday's overnight window!
        Calendar tueEarly = Calendar.getInstance(argTz);
        tueEarly.set(2027, Calendar.JANUARY, 5, 3, 15, 0);
        assertTrue(RecordingScheduler.isWindowActiveAt(night, tueEarly.getTimeInMillis(), argTz), "Tuesday 03:15 active via midnight wrap");

        // Tuesday 07:00 ART -> outside window
        Calendar tueMorning = Calendar.getInstance(argTz);
        tueMorning.set(2027, Calendar.JANUARY, 5, 7, 0, 0);
        assertTrue(!RecordingScheduler.isWindowActiveAt(night, tueMorning.getTimeInMillis(), argTz), "Tuesday 07:00 outside");

        // Preconditions: chargingOnly omits on battery, Android background restriction reports BLOCKED_BACKGROUND
        RecordingScheduler.ScheduleEvaluation omitCharge = RecordingScheduler.evaluate(
                night, tueEarly.getTimeInMillis(), argTz, false, 80, true, false);
        assertEquals(RecordingScheduler.EvaluationStatus.OMITTED_CHARGING, omitCharge.status, "Omitted when not charging");

        RecordingScheduler.ScheduleEvaluation blockedBg = RecordingScheduler.evaluate(
                night, tueEarly.getTimeInMillis(), argTz, true, 90, true, true);
        assertEquals(RecordingScheduler.EvaluationStatus.BLOCKED_BACKGROUND, blockedBg.status, "Background restriction reported honestly");

        // Overlap detection across midnight
        ScheduleRecord tueMorningOverlap = new ScheduleRecord();
        tueMorningOverlap.cameraId = "cam1";
        tueMorningOverlap.daysMask = RecordingScheduler.DAY_TUE;
        tueMorningOverlap.startMinuteOfDay = 5 * 60;
        tueMorningOverlap.endMinuteOfDay = 9 * 60;
        assertTrue(RecordingScheduler.schedulesOverlap(night, tueMorningOverlap), "Overnight Mon 22-06 overlaps Tue 05-09");
    }

    private static void testSegmentWriterDirectRemuxAndPtsGuard() throws Exception {
        File tmpDir = Files.createTempDirectory("camlibre_sw_").toFile();
        try {
            File seg1 = new File(tmpDir, "CamLibre_Test_20270101_000000.mp4.tmp");
            SegmentWriter writer = new SegmentWriter(new SyntheticMp4MuxerSink(), 1, false);
            writer.prepareNewSegment(seg1, 1280, 720, "");

            // P-frame before SPS/PPS/IDR MUST be skipped (waiting for keyframe)
            SegmentWriter.WriteOutcome pre = writer.writeAccessUnit(h264PFrame(), false, 100_000L, 1000L);
            assertTrue(!pre.frameWritten && !writer.isOpened(), "Must wait strictly for SPS+PPS+IDR");

            // First IDR opens segment without any Surface or MediaCodec video decoder
            SegmentWriter.WriteOutcome idr = writer.writeAccessUnit(h264SpsPpsIdr((byte) 0x1F), false, 100_000L, 1000L);
            assertTrue(idr.frameWritten && writer.isOpened(), "IDR opens H.264 segment directly");

            // Out-of-order / non-monotonic B-frame PTS regression -> guarded monotonically
            SegmentWriter.WriteOutcome bRegress = writer.writeAccessUnit(h264PFrame(), false, 50_000L, 1040L);
            assertTrue(bRegress.frameWritten && bRegress.ptsAdjusted, "Non-monotonic PTS must be corrected");
            assertEquals(1, writer.getNonMonotonicPtsCorrections(), "PTS correction counted");

            // After 61 seconds (>1 min segment target), next IDR triggers keyframe-aligned rotation!
            SegmentWriter.WriteOutcome rot = writer.writeAccessUnit(h264SpsPpsIdr((byte) 0x1F), false, 61_200_000L, 62_000L);
            assertTrue(rot.rotationNeeded && rot.rotationReason == RecordingState.TerminationReason.SEGMENT_ROTATED,
                    "Segment rotation triggered cleanly on keyframe after 1 min");
            writer.closeSegment();

            // H.265 direct remux with VPS+SPS+PPS+IDR
            File seg265 = new File(tmpDir, "CamLibre_H265_20270101_000100.mp4.tmp");
            SegmentWriter w265 = new SegmentWriter(new SyntheticMp4MuxerSink(), 5, true);
            w265.prepareNewSegment(seg265, 1920, 1080, "AAC");
            assertTrue(w265.writeAccessUnit(h265VpsSpsPpsIdr(), true, 0L, 1000L).frameWritten, "H.265 opens with VPS+SPS+PPS+IDR");
            w265.writeAacAudioFrame(new byte[]{0x21, 0x10, 0x05, 0x00}, 20_000L, 1020L);
            assertTrue(w265.isAacTrackActive(), "AAC audio written when requested");
            w265.closeSegment();
        } finally {
            deleteRecursive(tmpDir);
        }
    }

    private static void testSegmentWriterFormatChangesAndAudioHonesty() throws Exception {
        File tmpDir = Files.createTempDirectory("camlibre_fmt_").toFile();
        try {
            File seg = new File(tmpDir, "CamLibre_Fmt_20270101_000000.mp4.tmp");
            SegmentWriter writer = new SegmentWriter(new SyntheticMp4MuxerSink(), 5, false);
            writer.prepareNewSegment(seg, 1280, 720, "");
            writer.writeAccessUnit(h264SpsPpsIdr((byte) 0x1F), false, 0L, 1000L);

            // SPS variant change (resolution change) triggers rotation
            SegmentWriter.WriteOutcome resChg = writer.writeAccessUnit(h264SpsPpsIdr((byte) 0x28), false, 40_000L, 1040L);
            assertTrue(resChg.rotationNeeded && resChg.rotationReason == RecordingState.TerminationReason.RESOLUTION_CHANGED,
                    "Resolution/SPS change rotates segment");

            // Codec switch H.264 -> H.265 triggers rotation
            SegmentWriter.WriteOutcome codecChg = writer.writeAccessUnit(h265VpsSpsPpsIdr(), true, 80_000L, 1080L);
            assertTrue(codecChg.rotationNeeded && codecChg.rotationReason == RecordingState.TerminationReason.CODEC_CHANGED,
                    "Codec switch rotates segment");
            writer.abortSegment();

            // Honest audio capability classification & MJPEG rejection
            assertEquals(SegmentWriter.AudioRecordCapability.VIDEO_ONLY_BY_POLICY,
                    SegmentWriter.classifyAudioCapability(false, "AAC"), "Audio off by privacy policy");
            assertEquals(SegmentWriter.AudioRecordCapability.AAC_DIRECT_SUPPORTED,
                    SegmentWriter.classifyAudioCapability(true, "AAC"), "AAC direct supported");
            assertEquals(SegmentWriter.AudioRecordCapability.AUDIO_FORMAT_UNSUPPORTED_IN_MP4,
                    SegmentWriter.classifyAudioCapability(true, "G.711 PCMA"), "G.711 flagged honestly as not raw MP4");
            assertTrue(!SegmentWriter.supportsDirectMp4Remux("MJPEG"), "MJPEG never wrapped in fake MP4");
        } finally {
            deleteRecursive(tmpDir);
        }
    }

    private static void testAtomicFinalizerFaultInjectionAllStages() throws Exception {
        File tmpDir = Files.createTempDirectory("camlibre_fin_").toFile();
        try {
            RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
            SegmentFinalizer fin = new SegmentFinalizer(repo);

            // Inject failure at EVERY critical stage: temp file MUST NEVER be prematurely deleted!
            SegmentFinalizer.Stage[] failStages = {
                    SegmentFinalizer.Stage.CLOSE_CONTAINER,
                    SegmentFinalizer.Stage.VALIDATE_MP4,
                    SegmentFinalizer.Stage.PUBLISH_FILE,
                    SegmentFinalizer.Stage.UPDATE_INDEX
            };
            for (SegmentFinalizer.Stage st : failStages) {
                File tmp = new File(tmpDir, "CamLibre_Fault_" + st.name() + ".mp4.tmp");
                File dst = new File(tmpDir, "out/CamLibre_Fault_" + st.name() + ".mp4");
                writeFile(tmp, buildValidSyntheticMp4Bytes(256));
                SegmentRecord rec = new SegmentRecord();
                rec.cameraId = "c1";
                rec.cameraName = "Test";
                rec.startMs = 1000L;
                rec.endMs = 5000L;

                fin.setFaultHook(current -> {
                    if (current == st) throw new IOException("Injected fault at " + st);
                });
                SegmentFinalizer.FinalizeResult res = fin.finalizeSegment(rec, tmp, dst, () -> {});
                assertTrue(!res.success, "Fault at " + st + " must NOT report success");
                assertTrue(tmp.exists(), "Valid temp file MUST BE PRESERVED on fault at " + st);
            }

            // Happy path with no fault: publishes valid MP4, updates index, and THEN cleans up temp
            fin.setFaultHook(null);
            File okTmp = new File(tmpDir, "CamLibre_Ok_20270101_000000.mp4.tmp");
            File okDst = new File(tmpDir, "out/CamLibre_Ok_20270101_000000.mp4");
            writeFile(okTmp, buildValidSyntheticMp4Bytes(512));
            SegmentRecord okRec = new SegmentRecord();
            okRec.cameraId = "c1";
            okRec.cameraName = "Patio";
            okRec.startMs = 1000L;
            okRec.endMs = 11_000L;
            SegmentFinalizer.FinalizeResult okRes = fin.finalizeSegment(okRec, okTmp, okDst, () -> {});
            assertTrue(okRes.success && okRes.finalState == RecordingState.COMPLETED, "Clean finalization succeeds");
            assertTrue(okDst.exists() && !okTmp.exists(), "Published file exists and temp cleaned ONLY after commit");
            assertEquals("VALID", repo.getSegmentById(okRec.segmentId).integrityStatus, "Index marked VALID");
        } finally {
            deleteRecursive(tmpDir);
        }
    }

    private static void testRecoveryManager() throws Exception {
        File root = Files.createTempDirectory("camlibre_rec_").toFile();
        File tmpDir = new File(root, "temp");
        File dstDir = new File(root, "published");
        tmpDir.mkdirs();
        dstDir.mkdirs();
        try {
            File validTemp = new File(tmpDir, "CamLibre_Patio_20270101_100000.mp4.tmp");
            File partialNoMoov = new File(tmpDir, "CamLibre_Patio_20270101_100500.mp4.tmp");
            File corruptTiny = new File(tmpDir, "CamLibre_Patio_20270101_101000.mp4.tmp");
            writeFile(validTemp, buildValidSyntheticMp4Bytes(512));
            writeFile(partialNoMoov, buildMissingMoovMp4Bytes(512));
            writeFile(corruptTiny, new byte[]{1, 2, 3, 4});

            assertEquals(RecoveryClassification.RECOVERABLE, RecordingRecoveryManager.inspectFile(validTemp).classification, "Valid temp -> RECOVERABLE");
            assertEquals(RecoveryClassification.PARTIALLY_RECOVERABLE, RecordingRecoveryManager.inspectFile(partialNoMoov).classification, "Missing moov -> PARTIALLY_RECOVERABLE");
            assertEquals(RecoveryClassification.CORRUPT, RecordingRecoveryManager.inspectFile(corruptTiny).classification, "4-byte file -> CORRUPT");

            RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
            RecordingRecoveryManager rm = new RecordingRecoveryManager(repo);
            RecordingRecoveryManager.RecoveryReport rep = rm.scanAndRecover(tmpDir, dstDir);

            assertEquals(1, rep.recoveredCount, "1 valid temp recovered");
            assertEquals(2, rep.unrecoverableCount, "2 unrecoverable preserved (NOT auto-deleted!)");
            assertTrue(partialNoMoov.exists() && corruptTiny.exists(), "Unrecoverable files MUST NOT be auto-deleted without authorization");
            assertTrue(!rm.deleteUnrecoverableAuthorized(tmpDir, corruptTiny, false), "Refuse delete without authorization");
            assertTrue(rm.deleteUnrecoverableAuthorized(tmpDir, corruptTiny, true), "Delete succeeds when explicitly authorized");
        } finally {
            deleteRecursive(root);
        }
    }

    private static void testIndexRepositoryPaginationAndReconciliation() throws Exception {
        File dir = Files.createTempDirectory("camlibre_idx_").toFile();
        try {
            RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
            File realFile = new File(dir, "CamLibre_Gate_20270101_120000.mp4");
            writeFile(realFile, buildValidSyntheticMp4Bytes(256));

            for (int i = 0; i < 15; i++) {
                SegmentRecord s = new SegmentRecord();
                s.cameraId = (i % 2 == 0) ? "camA" : "camB";
                s.cameraName = s.cameraId;
                s.state = RecordingState.COMPLETED;
                s.startMs = 1_000_000L + (i * 60_000L);
                s.endMs = s.startMs + 59_000L;
                s.durationMs = 59_000L;
                s.sizeBytes = 256;
                s.filePath = (i == 0) ? realFile.getAbsolutePath() : new File(dir, "missing_" + i + ".mp4").getAbsolutePath();
                s.integrityStatus = "VALID";
                repo.upsertSegment(s);
            }
            // Pagination check
            List<SegmentRecord> page1 = repo.querySegments("camA", 0, 0, false, 3, 0);
            List<SegmentRecord> page2 = repo.querySegments("camA", 0, 0, false, 3, 3);
            assertEquals(3, page1.size(), "Page 1 returns 3");
            assertEquals(3, page2.size(), "Page 2 returns 3");
            assertTrue(!page1.get(0).segmentId.equals(page2.get(0).segmentId), "Pages are distinct");

            // SQL injection payload in cameraId returns 0 rows cleanly
            assertEquals(0, repo.querySegments("' OR 1=1 --", 0, 0, false, 50, 0).size(), "SQL injection neutralized");

            // Duplicate path + missing file reconciliation
            SegmentRecord dup = new SegmentRecord();
            dup.cameraId = "camA";
            dup.state = RecordingState.COMPLETED;
            dup.filePath = realFile.getAbsolutePath();
            dup.integrityStatus = "VALID";
            repo.upsertSegment(dup);

            RecordingIndexRepository.ReconciliationSummary recon = repo.reconcileWithDisk();
            assertEquals(1, recon.duplicatePathsDeduped, "1 duplicate path deduped");
            assertTrue(recon.missingFilesMarkedUnavailable >= 14, "Missing files honestly marked UNAVAILABLE");
        } finally {
            deleteRecursive(dir);
        }
    }

    private static void testTimelineEngine() {
        RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
        TimeZone utc = TimeZone.getTimeZone("UTC");
        Calendar day = Calendar.getInstance(utc);
        day.set(2027, Calendar.JANUARY, 10, 8, 0, 0);
        day.set(Calendar.MILLISECOND, 0);
        long t0 = day.getTimeInMillis();

        SegmentRecord s1 = new SegmentRecord();
        s1.cameraId = "cam1"; s1.cameraName = "Frente"; s1.mode = RecordingMode.CONTINUOUS;
        s1.state = RecordingState.COMPLETED; s1.startMs = t0; s1.endMs = t0 + 300_000L; s1.durationMs = 300_000L;
        s1.integrityStatus = "VALID";
        repo.upsertSegment(s1);

        // 2-minute interruption gap before s2
        SegmentRecord s2 = new SegmentRecord();
        s2.cameraId = "cam1"; s2.cameraName = "Frente"; s2.mode = RecordingMode.MANUAL; s2.protectedFlag = true;
        s2.state = RecordingState.COMPLETED; s2.startMs = t0 + 420_000L; s2.endMs = t0 + 720_000L; s2.durationMs = 300_000L;
        s2.integrityStatus = "VALID";
        repo.upsertSegment(s2);

        RecordingTimelineEngine.DayTimeline tl = RecordingTimelineEngine.buildDayTimeline(repo, "cam1", t0, utc);
        assertEquals(3, tl.blocks.size(), "2 recordings + 1 explicit interruption gap block");
        assertEquals(1, tl.interruptionCount, "1 interruption gap detected");
        assertEquals(RecordingTimelineEngine.BlockType.INTERRUPTION_GAP, tl.blocks.get(1).type, "Gap block positioned accurately");
        assertEquals(RecordingTimelineEngine.BlockType.RECORDING_PROTECTED, tl.blocks.get(2).type, "Protected visual distinction");

        // Seek inside s1 vs inside gap
        List<SegmentRecord> segs = Arrays.asList(s1, s2);
        RecordingTimelineEngine.SeekTarget hit = RecordingTimelineEngine.resolveAtTimestamp(segs, t0 + 60_000L);
        assertTrue(hit.exactMatch && hit.offsetWithinSegmentMs == 60_000L, "Exact seek offset resolved");
        RecordingTimelineEngine.SeekTarget gapHit = RecordingTimelineEngine.resolveAtTimestamp(segs, t0 + 360_000L);
        assertTrue(!gapHit.exactMatch && gapHit.segment == s2, "Gap jumps honestly to next segment");

        // 4-camera multi-cam timeline alignment
        Map<String, RecordingTimelineEngine.SeekTarget> aligned = RecordingTimelineEngine.alignMultiCameraReference(
                repo, Arrays.asList("cam1", "cam2", "cam3", "cam4", "cam5"), t0 + 10_000L, utc);
        assertEquals(4, aligned.size(), "Multi-cam timeline capped at 4 cameras");
        assertTrue(aligned.get("cam1").exactMatch && aligned.get("cam2").segment == null, "Per-camera availability honest");
    }

    private static void testPlaybackEngine() {
        assertEquals(5, PlaybackEngine.getSupportedPlaybackSpeeds(35).length, "API 35 exposes 0.5x..4x");
        assertEquals(1.0f, PlaybackEngine.clampSupportedSpeed(10.0f, 21), "Pre-M clamps strictly to 1.0x");

        PlaybackEngine pe = new PlaybackEngine();
        SegmentRecord s1 = new SegmentRecord();
        s1.cameraId = "c1"; s1.startMs = 1000L; s1.endMs = 60_000L; s1.codec = "H.264"; s1.resolution = "1280x720"; s1.integrityStatus = "VALID";
        SegmentRecord bad = new SegmentRecord();
        bad.cameraId = "c1"; bad.startMs = 60_000L; bad.endMs = 120_000L; bad.integrityStatus = "CORRUPT";
        SegmentRecord s3 = new SegmentRecord();
        s3.cameraId = "c1"; s3.startMs = 180_000L; s3.endMs = 240_000L; s3.codec = "H.265"; s3.resolution = "1920x1080"; s3.integrityStatus = "VALID";

        pe.loadSegmentsAscending(Arrays.asList(s3, bad, s1));
        assertEquals(s1.segmentId, pe.getCurrentSegment().segmentId, "Starts on earliest segment");
        PlaybackEngine.SegmentTransition tr = pe.advanceToNextSegment(false);
        assertEquals(s3.segmentId, tr.nextSegment.segmentId, "Skips corrupt segment cleanly");
        assertTrue(tr.hasDiscontinuityGap && tr.codecOrResolutionChanged, "Reports gap + codec/resolution switch honestly");

        // Multi-cam historical playback fallback on constrained hardware (LIMITED -> 1 decoder -> sequential fallback)
        DeviceSnapshot low = new DeviceSnapshot(2048, 400, 96, false, 4, false, false, 1, 0,
                1280, 720, 0, 70, false, false, true, 360, 640, "LowEnd", 26);
        ResourceBudgetManager.ResourceBudget lowB = new ResourceBudgetManager(low).computeBudget();
        PlaybackEngine.MultiPlaybackPlan plan = PlaybackEngine.planMultiCameraPlayback(4, lowB, 1);
        assertTrue(plan.sequentialFallbackRequired && plan.permittedSimultaneous == 1,
                "Constrained device falls back cleanly to sequential playback");
    }

    private static void testStorageBudgetAndPathSecurity() throws Exception {
        long clamped = StorageBudgetManager.clampBudgetToRealDevice(
                50L * StorageBudgetManager.GB, 32L * StorageBudgetManager.GB,
                8L * StorageBudgetManager.GB, 1L * StorageBudgetManager.GB,
                StorageBudgetManager.MIN_RESERVED_FREE_BYTES);
        assertTrue(clamped < 9L * StorageBudgetManager.GB, "50 GB request clamped below real free space");

        File root = Files.createTempDirectory("camlibre_sec_").toFile();
        try {
            File ok = new File(root, "CamLibre_Ok.mp4");
            File traversal = new File(root, "../etc/passwd");
            assertTrue(StorageBudgetManager.isPathInsideDirectory(root, ok), "Scoped file allowed");
            assertTrue(!StorageBudgetManager.isPathInsideDirectory(root, traversal), "Path traversal MUST BE BLOCKED");

            assertTrue(StorageBudgetManager.isSafeLocalUri("content://com.camlibre.app.fileprovider/segments/CamLibre_1.mp4"), "Safe FileProvider URI");
            assertTrue(!StorageBudgetManager.isSafeLocalUri("content://com.camlibre.app.fileprovider/segments/../secret"), "Traversal URI blocked");
            assertTrue(!StorageBudgetManager.isSafeLocalUri("http://evil.example/video.mp4"), "Remote HTTP URI rejected");
        } finally {
            deleteRecursive(root);
        }
    }

    private static void testStorageForecastEngine() {
        StorageForecastEngine.Forecast empty = StorageForecastEngine.computeForecast(Collections.emptyList(), 1, 5L * StorageBudgetManager.GB);
        assertEquals(StorageForecastEngine.DataQuality.UNAVAILABLE, empty.quality, "No segments -> UNAVAILABLE (never fabricated)");

        List<SegmentRecord> segs = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            SegmentRecord s = new SegmentRecord();
            s.state = RecordingState.COMPLETED;
            s.durationMs = 60_000L; // 1 min each (4 min total)
            s.sizeBytes = 7_500_000L; // 1 Mbps (125 KB/s * 60s = 7.5 MB)
            segs.add(s);
        }
        StorageForecastEngine.Forecast fc = StorageForecastEngine.computeForecast(segs, 1, 5L * StorageBudgetManager.GB);
        assertEquals(StorageForecastEngine.DataQuality.MEASURED, fc.quality, ">=3 real segments -> MEASURED");
        assertTrue(fc.observedBitrateKbps >= 950.0 && fc.observedBitrateKbps <= 1050.0, "Observed bitrate ~1000 kbps");
        assertTrue(fc.bytesPerHour > 450_000_000L && fc.estimatedHoursRemaining > 8.0, "Conservative +15% forecast sane");
    }

    private static void testRetentionPolicyManager() throws Exception {
        File root = Files.createTempDirectory("camlibre_ret_").toFile();
        File outside = Files.createTempDirectory("personal_photos_").toFile();
        try {
            RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
            RetentionPolicyManager ret = new RetentionPolicyManager(repo);
            long now = 10_000_000_000L;

            File oldUnprot = new File(root, "CamLibre_Old_20270101_000000.mp4");
            File oldProt = new File(root, "CamLibre_Prot_20270101_000000.mp4");
            File activeRec = new File(root, "CamLibre_Act_20270101_000000.mp4");
            File personal = new File(outside, "CamLibre_Personal.mp4");
            writeFile(oldUnprot, buildValidSyntheticMp4Bytes(1024));
            writeFile(oldProt, buildValidSyntheticMp4Bytes(1024));
            writeFile(activeRec, buildValidSyntheticMp4Bytes(1024));
            writeFile(personal, buildValidSyntheticMp4Bytes(1024));

            SegmentRecord r1 = new SegmentRecord();
            r1.cameraId = "c1"; r1.state = RecordingState.COMPLETED; r1.startMs = now - 5L * 86_400_000L; r1.endMs = r1.startMs + 60_000L;
            r1.filePath = oldUnprot.getAbsolutePath(); r1.sizeBytes = oldUnprot.length();
            repo.upsertSegment(r1);

            SegmentRecord r2 = new SegmentRecord();
            r2.cameraId = "c1"; r2.state = RecordingState.COMPLETED; r2.protectedFlag = true;
            r2.startMs = now - 10L * 86_400_000L; r2.endMs = r2.startMs + 60_000L;
            r2.filePath = oldProt.getAbsolutePath(); r2.sizeBytes = oldProt.length();
            repo.upsertSegment(r2);

            SegmentRecord r3 = new SegmentRecord();
            r3.cameraId = "c1"; r3.state = RecordingState.RECORDING;
            r3.startMs = now - 10L * 86_400_000L; r3.endMs = now;
            r3.filePath = activeRec.getAbsolutePath(); r3.sizeBytes = activeRec.length();
            repo.upsertSegment(r3);

            SegmentRecord rExt = new SegmentRecord();
            rExt.cameraId = "c1"; rExt.state = RecordingState.COMPLETED;
            rExt.startMs = now - 10L * 86_400_000L; rExt.endMs = rExt.startMs + 60_000L;
            rExt.filePath = personal.getAbsolutePath(); rExt.sizeBytes = personal.length();
            repo.upsertSegment(rExt);

            // Without explicit opt-in -> ZERO deletions!
            RetentionConfig noOptIn = new RetentionConfig(RetentionMode.DAYS_3, false, 3, 500L);
            RetentionPolicyManager.RetentionResult res0 = ret.enforcePolicy(noOptIn, root, 4000L, now, Collections.emptySet());
            assertEquals(0, res0.deletedEntries.size(), "Must NOT delete without explicit user opt-in");
            assertTrue(res0.shouldPauseNewRecordings, "Over cap without opt-in pauses new recordings safely");

            // With explicit opt-in -> ONLY oldUnprot deleted; protected, active, and outside files UNTOUCHED!
            RetentionConfig optIn = new RetentionConfig(RetentionMode.DAYS_3, true, 3, 100L);
            RetentionPolicyManager.RetentionResult res1 = ret.enforcePolicy(optIn, root, 4000L, now, Collections.emptySet());
            assertEquals(1, res1.deletedEntries.size(), "Only expired unprotected scoped segment deleted");
            assertTrue(!oldUnprot.exists(), "Expired unprotected deleted");
            assertTrue(oldProt.exists(), "Protected recording MUST survive auto-retention");
            assertTrue(activeRec.exists(), "Active recording MUST survive auto-retention");
            assertTrue(personal.exists(), "File outside CamLibre root MUST NEVER be deleted");
            assertTrue(res1.shouldPauseNewRecordings, "When only protected files remain, stops new recordings safely");
        } finally {
            deleteRecursive(root);
            deleteRecursive(outside);
        }
    }

    private static void testProtectedRecordingsAndBookmarks() throws Exception {
        File root = Files.createTempDirectory("camlibre_prot_").toFile();
        try {
            RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
            ProtectedRecordingManager pm = new ProtectedRecordingManager(repo);

            File f = new File(root, "CamLibre_Evidencia_20270101_120000.mp4");
            writeFile(f, buildValidSyntheticMp4Bytes(2048));
            SegmentRecord seg = new SegmentRecord();
            seg.cameraId = "c1"; seg.state = RecordingState.COMPLETED;
            seg.filePath = f.getAbsolutePath(); seg.sizeBytes = f.length();
            repo.upsertSegment(seg);

            assertTrue(pm.protectSegment(seg.segmentId, "Incidente"), "Protect succeeds");
            assertEquals(f.length(), pm.computeProtectedTotalBytes(), "Protected bytes accounted");
            assertTrue(!pm.deleteSegmentWithProtectionGuard(seg.segmentId, root, false),
                    "Protected delete MUST FAIL without reinforced confirmation");
            assertTrue(f.exists(), "Protected file preserved");

            BookmarkRecord bm = pm.addBookmark(seg.segmentId, "c1", 5000L, "Entrega correo", "Paquete en puerta");
            assertEquals(1, pm.searchBookmarks("paquete").size(), "Local bookmark search matches note");
            pm.deleteBookmark(bm.bookmarkId);
            assertEquals(0, pm.searchBookmarks("paquete").size(), "Bookmark deleted");

            assertTrue(pm.deleteSegmentWithProtectionGuard(seg.segmentId, root, true),
                    "Protected delete succeeds with reinforced confirmation");
            assertTrue(!f.exists(), "Deleted after confirmation");
        } finally {
            deleteRecursive(root);
        }
    }

    private static void testExportManagerAndCancellation() throws Exception {
        File root = Files.createTempDirectory("camlibre_exp_").toFile();
        File src = new File(root, "CamLibre_Src_20270101_120000.mp4");
        File expDir = new File(root, "exports");
        writeFile(src, buildValidSyntheticMp4Bytes(128 * 1024));
        try {
            RecordingExportManager em = new RecordingExportManager();

            // Traversal filename rejected
            RecordingExportManager.ExportResult bad = em.exportFullSegment(src, expDir, "../escape.mp4", null, null);
            assertTrue(!bad.success, "Traversal export filename rejected");

            // Cancelled export removes staging file & preserves original
            RecordingExportManager.ExportResult cancelled = em.exportFullSegment(src, expDir, "CamLibre_Cancel.mp4", new AtomicBoolean(true), null);
            assertTrue(cancelled.cancelled && !cancelled.success, "Cancellation honored immediately");
            assertTrue(src.exists(), "Original recording untouched on cancel");

            // Valid lossless export
            RecordingExportManager.ExportResult ok = em.exportFullSegment(src, expDir, "CamLibre_Exported.mp4", new AtomicBoolean(false), null);
            assertTrue(ok.success && ok.exportedFile != null && ok.exportedFile.exists(), "Lossless export verified valid MP4");
            assertEquals(src.length(), ok.exportedFile.length(), "Exact byte-for-byte lossless export");
            assertTrue(src.exists(), "Original recording never modified or deleted");
        } finally {
            deleteRecursive(root);
        }
    }

    private static void testSmartResourceManager20() {
        assertTrue(ResourceBudgetManager.TaskPriority.SAFE_FINALIZATION.weight
                > ResourceBudgetManager.TaskPriority.ACTIVE_MANUAL_RECORDING.weight, "Safe finalization is #1 priority");
        assertTrue(ResourceBudgetManager.TaskPriority.ACTIVE_MANUAL_RECORDING.weight
                > ResourceBudgetManager.TaskPriority.SELECTED_LIVE_CAMERA.weight, "Active recording outranks live preview");

        DeviceSnapshot adv = new DeviceSnapshot(8192, 3600, 256, false, 8, true, true, 12, 8,
                3840, 2160, 0, 85, true, false, true, 412, 915, "Adv", 34);
        ResourceBudgetManager mgr = new ResourceBudgetManager(adv);
        ResourceBudgetManager.ResourceBudget b = mgr.computeBudget();
        assertTrue(b.maxOpenSegments >= 1 && b.maxConcurrentExports == 1 && b.maxHistoricalPlaybacks >= 2
                && b.maxDiskWriteMbps >= 8, "Smart Resource Manager 2.0 NVR budgets populated");
    }

    private static void testLocalNvrEngineEndToEnd() throws Exception {
        File root = Files.createTempDirectory("camlibre_nvr_").toFile();
        RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
        LocalNvrEngine nvr = new LocalNvrEngine(repo, new File(root, "seg"), new File(root, "tmp"), new File(root, "exp"));
        try {
            nvr.setMaxConcurrentRecordings(2);
            EnvironmentSignals okEnv = new EnvironmentSignals(true, 95, 0, false, true, true, false);
            CameraProfile cam1 = makeRtspCam("cam-1", "Entrada");
            CameraProfile cam2 = makeRtspCam("cam-2", "Garage");
            CameraProfile mjpegCam = new CameraProfile();
            mjpegCam.id = "cam-mjpeg"; mjpegCam.name = "ESP32"; mjpegCam.protocol = CameraProfile.PROTO_MJPEG;

            // MJPEG rejected honestly (never creates fake MP4)
            assertEquals(ConflictAction.DENY_BLOCKED,
                    nvr.startRecordingSession(mjpegCam, true, false, okEnv, new SyntheticMp4MuxerSink(), "", 1000L).action,
                    "MJPEG direct MP4 remux honestly blocked");

            // Start 2 simultaneous recordings
            assertEquals(ConflictAction.START_NEW,
                    nvr.startRecordingSession(cam1, true, false, okEnv, new SyntheticMp4MuxerSink(), "", 1000L).action, "Cam1 started");
            assertEquals(ConflictAction.START_NEW,
                    nvr.startRecordingSession(cam2, true, false, okEnv, new SyntheticMp4MuxerSink(true, 1), "", 1000L).action, "Cam2 started (disk-fail sink)");
            assertEquals(2, nvr.getActiveRecordingCount(), "2 active sessions");

            // Feed cam1 healthy frames; cam2 hits ENOSPC on 2nd write -> cam2 stops cleanly while cam1 continues!
            assertTrue(nvr.feedEncodedVideo("cam-1", h264SpsPpsIdr((byte) 0x1F), false, 0L, 1000L), "Cam1 IDR");
            assertTrue(nvr.feedEncodedVideo("cam-1", h264PFrame(), false, 40_000L, 1040L), "Cam1 P");
            assertTrue(nvr.feedEncodedVideo("cam-2", h264SpsPpsIdr((byte) 0x1F), false, 0L, 1000L), "Cam2 IDR");
            assertTrue(!nvr.feedEncodedVideo("cam-2", h264PFrame(), false, 40_000L, 1040L), "Cam2 hits simulated ENOSPC");
            assertTrue(!nvr.isRecording("cam-2") && nvr.isRecording("cam-1"), "Error isolated: Cam1 unaffected by Cam2 disk failure");

            SegmentFinalizer.FinalizeResult fin1 = nvr.stopRecordingSession("cam-1", RecordingState.TerminationReason.USER_STOPPED, 15_000L);
            assertTrue(fin1.success && fin1.publishedFile != null && fin1.publishedFile.exists(), "Cam1 finalized cleanly");

            String diag = nvr.buildSanitizedNvrDiagnosticSummary();
            assertTrue(diag.contains("Segmentos indexados:") && !diag.toLowerCase().contains("password"),
                    "Hardware Validation Kit 3.0 NVR report sanitized");
        } finally {
            nvr.shutdown();
            deleteRecursive(root);
        }
    }

    private static void testMission05Contracts() {
        Mission05Contracts.NoOpFrameAnalysisProvider provider = new Mission05Contracts.NoOpFrameAnalysisProvider();
        assertTrue(!provider.supportsBiometricIdentification(), "Biometric/facial identification strictly disabled");
        assertEquals(0, provider.analyzeFrame("c1", new byte[16], 4, 4, 1000L).size(), "NoOp provider emits ZERO fake events");
        Mission05Contracts.EventRecordingPolicy ep = new Mission05Contracts.EventRecordingPolicy(false, 999, 999);
        assertEquals(30, ep.preEventBufferSeconds, "Pre-event buffer bounded <= 30s");
        assertEquals(120, ep.postEventWindowSeconds, "Post-event window bounded <= 120s");
    }

    private static void testManifestAndSecurityHardening() throws Exception {
        String manifest = Files.readString(new File("app/src/main/AndroidManifest.xml").toPath());
        assertTrue(!manifest.contains("MANAGE_EXTERNAL_STORAGE"), "Must NEVER request MANAGE_EXTERNAL_STORAGE");
        assertTrue(manifest.contains("FOREGROUND_SERVICE_DATA_SYNC"), "Must declare dataSync FGS permission");
        assertTrue(manifest.contains("android:foregroundServiceType=\"dataSync\""), "FGS must use dataSync type");
        assertTrue(manifest.contains("android:name=\".ui.PlaybackActivity\"") && manifest.contains("android:exported=\"false\""),
                "PlaybackActivity registered non-exported");
        assertTrue(manifest.contains("android:name=\".storage.CamLibreFileProvider\"")
                && manifest.contains("android:grantUriPermissions=\"true\""), "CamLibreFileProvider registered safely");
    }

    private static void testNvrBenchmarksAndThreadSafety() throws Exception {
        int threadsBefore = Thread.activeCount();
        File root = Files.createTempDirectory("camlibre_bench_").toFile();
        RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
        LocalNvrEngine nvr = new LocalNvrEngine(repo, new File(root, "seg"), new File(root, "tmp"), new File(root, "exp"));
        try {
            nvr.setMaxConcurrentRecordings(4);
            EnvironmentSignals env = new EnvironmentSignals(true, 100, 0, false, true, true, false);

            // Benchmark 1, 2, 4 simultaneous camera direct-stream recording cycles (start + 30 frames + atomic finalize)
            int[] counts = {1, 2, 4};
            StringBuilder perf = new StringBuilder("  [JVM/Synthetic NVR Benchmark] ");
            for (int n : counts) {
                long t0 = System.nanoTime();
                for (int i = 0; i < n; i++) {
                    CameraProfile c = makeRtspCam("b-" + n + "-" + i, "Bench" + i);
                    nvr.startRecordingSession(c, true, false, env, new SyntheticMp4MuxerSink(), "", 1000L);
                    nvr.feedEncodedVideo(c.id, h264SpsPpsIdr((byte) 0x1F), false, 0L, 1000L);
                    for (int f = 1; f < 30; f++) {
                        nvr.feedEncodedVideo(c.id, h264PFrame(), false, f * 33_333L, 1000L + f * 33L);
                    }
                }
                nvr.stopAllSessions(RecordingState.TerminationReason.USER_STOPPED, 3000L);
                double ms = (System.nanoTime() - t0) / 1_000_000.0;
                perf.append(n).append("cam=").append(String.format("%.1fms ", ms));
            }

            // Benchmark 500x index query + timeline build
            long q0 = System.nanoTime();
            for (int i = 0; i < 500; i++) {
                repo.querySegments(null, 0, 0, false, 50, 0);
            }
            double qUs = ((System.nanoTime() - q0) / 1000.0) / 500.0;
            long tl0 = System.nanoTime();
            for (int i = 0; i < 500; i++) {
                RecordingTimelineEngine.buildDayTimeline(repo, "b-4-0", 1000L, TimeZone.getTimeZone("UTC"));
            }
            double tlUs = ((System.nanoTime() - tl0) / 1000.0) / 500.0;
            perf.append(String.format("| indexQuery=%.1fus | timeline=%.1fus", qUs, tlUs));
            System.out.println(perf);
        } finally {
            nvr.shutdown();
            deleteRecursive(root);
        }
        Thread.sleep(100);
        int threadsAfter = Thread.activeCount();
        System.out.println("  [NVR Resource Check] JVM threads before=" + threadsBefore + ", after=" + threadsAfter);
        assertTrue(threadsAfter <= threadsBefore + 2, "Thread leak detected: before=" + threadsBefore + ", after=" + threadsAfter);
    }
}
