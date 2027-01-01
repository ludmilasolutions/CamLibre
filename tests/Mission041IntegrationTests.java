import com.camlibre.app.engine.CameraConnectionManager;
import com.camlibre.app.engine.CameraEngine;
import com.camlibre.app.engine.CameraSession;
import com.camlibre.app.media.Mp4IntegrityChecker;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.nvr.LocalNvrEngine;
import com.camlibre.app.nvr.PlaybackEngine;
import com.camlibre.app.nvr.RecordingIndexRepository;
import com.camlibre.app.nvr.RecordingIndexRepository.ScheduleRecord;
import com.camlibre.app.nvr.RecordingIndexRepository.SegmentRecord;
import com.camlibre.app.nvr.RecordingPolicyEngine.CameraRecordingPolicy;
import com.camlibre.app.nvr.RecordingPolicyEngine.ConflictAction;
import com.camlibre.app.nvr.RecordingPolicyEngine.EnvironmentSignals;
import com.camlibre.app.nvr.RecordingPolicyEngine.RecordingMode;
import com.camlibre.app.nvr.RecordingRecoveryManager;
import com.camlibre.app.nvr.RecordingScheduler;
import com.camlibre.app.nvr.RecordingState;
import com.camlibre.app.nvr.RecordingTimelineEngine;
import com.camlibre.app.nvr.RetentionPolicyManager;
import com.camlibre.app.nvr.SegmentFinalizer;
import com.camlibre.app.nvr.SegmentWriter;

import lab.DeviceLabSimulators.MockRtspServer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * CAMLIBRE — MISSION 04.1 Real Production-Path Integration & Reliability Suite (8 suites).
 * Invokes real production entry points: MockRtspServer -> CameraConnectionManager -> CameraSession ->
 * MediaPipeline -> EncodedFrameTap -> LocalNvrEngine -> SegmentWriter -> SegmentFinalizer ->
 * RecordingIndexRepository -> RecordingTimelineEngine -> PlaybackEngine.
 */
public class Mission041IntegrationTests {

    private static int passed = 0;
    private static int failed = 0;

    interface TestFn { void run() throws Exception; }

    private static void assertTrue(boolean c, String msg) { if (!c) throw new AssertionError(msg); }
    private static void assertEquals(Object e, Object a, String msg) {
        if ((e == null && a != null) || (e != null && !e.equals(a)))
            throw new AssertionError(msg + " (expected=" + e + ", actual=" + a + ")");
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

    private static void writeFile(File f, byte[] d) throws IOException {
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        try (FileOutputStream fos = new FileOutputStream(f)) { fos.write(d); }
    }

    private static final class LabSink implements SegmentWriter.MuxerSink {
        private File target;
        private int total = 0;
        private final CountDownLatch frameLatch;
        LabSink(CountDownLatch latch) { this.frameLatch = latch; }
        @Override public void open(File out, String m, int w, int h, byte[] c0, byte[] c1, boolean a, int sr, int ch) throws IOException {
            this.target = out; writeFile(out, validMp4(64));
        }
        @Override public void writeVideoSample(byte[] d, long pts, boolean kf) {
            total += d.length;
            if (frameLatch != null) frameLatch.countDown();
        }
        @Override public void writeAudioSample(byte[] d, long pts) { total += d.length; }
        @Override public void closeAndFinalize() throws IOException {
            if (target != null) writeFile(target, validMp4(Math.max(256, total)));
        }
        @Override public void abortAndRelease() {}
    }

    private static byte[] h264Idr() {
        return new byte[]{
                0, 0, 0, 1, 0x67, 0x42, 0x00, 0x1F,
                0, 0, 0, 1, 0x68, (byte) 0xCE, 0x3C, (byte) 0x80,
                0, 0, 0, 1, 0x65, (byte) 0x88, (byte) 0x84, 0x21, 0x11, 0x22
        };
    }

    private static void delRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) { File[] l = f.listFiles(); if (l != null) for (File c : l) delRec(c); }
        f.delete();
    }

    public static void main(String[] args) {
        runTest("01. End-to-End Headless Production Flow: MockRtspServer -> CameraSession -> MediaPipeline -> NVR -> MP4 -> Index -> Timeline -> Playback",
                Mission041IntegrationTests::testEndToEndHeadlessProductionFlow);
        runTest("02. Zero Filename Collision: two cameras with identical display names recording at exact same millisecond",
                Mission041IntegrationTests::testCollisionProofIdenticalCameraNames);
        runTest("03. Recovery Safety: active temp files NEVER touched while orphan .publishing files ARE recovered",
                Mission041IntegrationTests::testRecoveryExcludesActiveFilesAndRecoversPublishing);
        runTest("04. Live Schedule Evaluator (evaluateSchedulesTick) starts/stops scheduled recordings deterministically",
                Mission041IntegrationTests::testLiveScheduleEvaluator);
        runTest("05. Intelligent Storage 2.0 auto-enforcement: blocks when over budget without opt-in & reclaims with opt-in",
                Mission041IntegrationTests::testIntelligentStorageAutoEnforcement);
        runTest("06. Deep MP4 Integrity Separation: honest STRUCTURALLY_VALID fallback on JVM (never false TRACK_VERIFIED)",
                Mission041IntegrationTests::testDeepMp4IntegrityHonesty);
        runTest("07. Off-UI Async Finalization & Per-Session Lock Isolation across concurrent cameras",
                Mission041IntegrationTests::testAsyncFinalizationAndSessionIsolation);
        runTest("08. Headless Session Reuse: never creates duplicate CameraSession when live session already exists",
                Mission041IntegrationTests::testHeadlessSessionReuseNoDuplicates);

        System.out.println("\n=== MISSION 04.1 INTEGRATION QA SUMMARY ===");
        System.out.println("Passed: " + passed + " | Failed: " + failed + " | Total: " + (passed + failed));
        if (failed > 0) System.exit(1);
    }

    private static void testEndToEndHeadlessProductionFlow() throws Exception {
        File root = Files.createTempDirectory("camlibre_m041_e2e_").toFile();
        MockRtspServer rtsp = new MockRtspServer(MockRtspServer.Mode.H264_PCMA);
        CameraConnectionManager connMgr = CameraEngine.getInstance().getConnectionManager();
        RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
        LocalNvrEngine nvr = new LocalNvrEngine(repo, new File(root, "seg"), new File(root, "tmp"), new File(root, "exp"));
        try {
            nvr.attachToConnectionManager(connMgr);
            CameraProfile cam = new CameraProfile();
            cam.id = "e2e-cam-1";
            cam.name = "Entrada";
            cam.protocol = CameraProfile.PROTO_RTSP;
            cam.streamUrl = "rtsp://127.0.0.1:" + rtsp.getPort() + "/stream1";

            CountDownLatch gotEncodedFrame = new CountDownLatch(1);
            EnvironmentSignals env = new EnvironmentSignals(true, 100, 0, false, true, true, false);
            long tStart = System.currentTimeMillis();

            assertEquals(ConflictAction.START_NEW,
                    nvr.startLiveOrHeadlessRecording(cam, true, false, env, new LabSink(gotEncodedFrame), "", tStart, null).action,
                    "Headless recording started via real CameraConnectionManager");
            assertTrue(gotEncodedFrame.await(5, TimeUnit.SECONDS),
                    "Real MockRtspServer H.264 frames MUST flow through CameraSession -> MediaPipeline -> LocalNvrEngine WITHOUT Surface!");

            SegmentFinalizer.FinalizeResult fin = nvr.stopRecordingSession(
                    cam.id, RecordingState.TerminationReason.USER_STOPPED, tStart + 5000L);
            assertTrue(fin.success && fin.publishedFile != null && fin.publishedFile.exists(),
                    "MP4 finalized & published from live RTSP stream");

            // Verify SQLite Index -> Timeline -> PlaybackEngine end-to-end
            RecordingTimelineEngine.DayTimeline tl = RecordingTimelineEngine.buildDayTimeline(
                    repo, cam.id, tStart, TimeZone.getDefault());
            assertTrue(!tl.blocks.isEmpty(), "Timeline populated from real NVR recording");

            PlaybackEngine pb = new PlaybackEngine();
            pb.loadSegmentsAscending(repo.querySegments(cam.id, 0, 0, false, 50, 0));
            assertTrue(pb.getCurrentSegment() != null && pb.getCurrentSegment().filePath.equals(fin.publishedFile.getAbsolutePath()),
                    "PlaybackEngine loads exact published MP4 segment");
        } finally {
            nvr.shutdown();
            connMgr.closeAllSessions();
            rtsp.close();
            delRec(root);
        }
    }

    private static void testCollisionProofIdenticalCameraNames() {
        long sameMs = 1798800000123L;
        String f1 = LocalNvrEngine.buildCollisionProofSegmentFilename("Entrada", "cam-alpha-1", "nvr-aaaa", "seg-1111", sameMs);
        String f2 = LocalNvrEngine.buildCollisionProofSegmentFilename("Entrada", "cam-beta-2", "nvr-bbbb", "seg-2222", sameMs);
        assertTrue(!f1.equals(f2), "Identical camera names at exact same ms MUST produce distinct filenames");
        assertTrue(f1.startsWith("CamLibre_") && f1.endsWith(".mp4"), "Safe CamLibre prefix & extension");
    }

    private static void testRecoveryExcludesActiveFilesAndRecoversPublishing() throws Exception {
        File root = Files.createTempDirectory("camlibre_m041_rec_").toFile();
        File segDir = new File(root, "seg");
        File tmpDir = new File(root, "tmp");
        RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
        LocalNvrEngine nvr = new LocalNvrEngine(repo, segDir, tmpDir, new File(root, "exp"));
        try {
            CameraProfile cam = new CameraProfile();
            cam.id = "active-1"; cam.name = "Patio"; cam.protocol = CameraProfile.PROTO_RTSP;
            EnvironmentSignals env = new EnvironmentSignals(true, 100, 0, false, true, true, false);
            nvr.startRecordingSession(cam, true, false, env, new LabSink(null), "", 1000L);
            nvr.feedEncodedVideo(cam.id, h264Idr(), false, 0L, 1000L);

            File activeTmp = nvr.getActiveSession(cam.id).writer.getActiveTempFile();
            assertTrue(activeTmp != null && activeTmp.exists(), "Active temp file exists");

            // Create an orphan .publishing file in segDir (simulating crash mid-publish)
            File orphanPub = new File(segDir, "CamLibre_Orphan_20270101_000000.mp4.publishing");
            writeFile(orphanPub, validMp4(512));

            RecordingRecoveryManager.RecoveryReport rep = nvr.runStartupRecovery();
            assertTrue(activeTmp.exists(), "Active temp file MUST NEVER be touched or deleted by recovery!");
            assertEquals(1, rep.recoveredCount, "Orphan .publishing file recovered cleanly");
            assertTrue(!orphanPub.exists(), "Orphan .publishing moved to published segment");
        } finally {
            nvr.shutdown();
            delRec(root);
        }
    }

    private static void testLiveScheduleEvaluator() throws Exception {
        File root = Files.createTempDirectory("camlibre_m041_sch_").toFile();
        RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
        LocalNvrEngine nvr = new LocalNvrEngine(repo, new File(root, "seg"), new File(root, "tmp"), new File(root, "exp"));
        try {
            CameraProfile cam = new CameraProfile();
            cam.id = "sch-cam"; cam.name = "Comercio"; cam.protocol = CameraProfile.PROTO_RTSP;

            CameraRecordingPolicy pol = new CameraRecordingPolicy(cam.id);
            pol.mode = RecordingMode.SCHEDULED;
            repo.savePolicy(pol);

            ScheduleRecord sch = new ScheduleRecord();
            sch.cameraId = cam.id;
            sch.daysMask = RecordingScheduler.DAYS_ALL;
            sch.startMinuteOfDay = 8 * 60;
            sch.endMinuteOfDay = 12 * 60;
            repo.upsertSchedule(sch);

            TimeZone utc = TimeZone.getTimeZone("UTC");
            Calendar inside = Calendar.getInstance(utc);
            inside.set(2027, Calendar.JANUARY, 4, 10, 0, 0);
            Calendar outside = Calendar.getInstance(utc);
            outside.set(2027, Calendar.JANUARY, 4, 13, 0, 0);

            EnvironmentSignals env = new EnvironmentSignals(true, 100, 0, false, true, true, false);
            int started = nvr.evaluateSchedulesTick(Collections.singletonList(cam), env,
                    inside.getTimeInMillis(), utc, false, new LabSink(null), null);
            assertEquals(1, started, "Schedule tick starts recording inside window");
            assertTrue(nvr.isRecording(cam.id), "Camera actively recording");

            nvr.evaluateSchedulesTick(Collections.singletonList(cam), env,
                    outside.getTimeInMillis(), utc, false, new LabSink(null), null);
            assertTrue(!nvr.isRecording(cam.id), "Schedule tick stops recording when window ends");
        } finally {
            nvr.shutdown();
            delRec(root);
        }
    }

    private static void testIntelligentStorageAutoEnforcement() throws Exception {
        File root = Files.createTempDirectory("camlibre_m041_st_").toFile();
        File segDir = new File(root, "seg");
        RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
        LocalNvrEngine nvr = new LocalNvrEngine(repo, segDir, new File(root, "tmp"), new File(root, "exp"));
        try {
            File existing = new File(segDir, "CamLibre_Old_20270101_000000.mp4");
            writeFile(existing, validMp4(4096));
            SegmentRecord oldRec = new SegmentRecord();
            oldRec.cameraId = "c1"; oldRec.state = RecordingState.COMPLETED;
            oldRec.startMs = 1000L; oldRec.endMs = 2000L;
            oldRec.filePath = existing.getAbsolutePath(); oldRec.sizeBytes = existing.length();
            repo.upsertSegment(oldRec);

            // Budget smaller than existing file, opt-in FALSE -> MUST block new recording and preserve old file!
            nvr.setRetentionConfig(new RetentionPolicyManager.RetentionConfig(
                    RetentionPolicyManager.RetentionMode.STORAGE_CAP_ONLY, false, 7, 1024L));
            CameraProfile cam = new CameraProfile();
            cam.id = "c1"; cam.name = "Cam1"; cam.protocol = CameraProfile.PROTO_RTSP;
            EnvironmentSignals env = new EnvironmentSignals(true, 100, 0, false, true, true, false);
            assertEquals(ConflictAction.STOP_FOR_SAFETY,
                    nvr.startRecordingSession(cam, true, false, env, new LabSink(null), "", 5000L).action,
                    "Over budget without opt-in must pause new recording");
            assertTrue(existing.exists(), "Existing recording preserved");

            // Enable opt-in -> auto-reclaims old unprotected segment and allows new recording!
            nvr.setRetentionConfig(new RetentionPolicyManager.RetentionConfig(
                    RetentionPolicyManager.RetentionMode.STORAGE_CAP_ONLY, true, 7, 1024L));
            assertEquals(ConflictAction.START_NEW,
                    nvr.startRecordingSession(cam, true, false, env, new LabSink(null), "", 6000L).action,
                    "With opt-in, old unprotected reclaimed and new recording allowed");
            assertTrue(!existing.exists(), "Old unprotected segment reclaimed");
        } finally {
            nvr.shutdown();
            delRec(root);
        }
    }

    private static void testDeepMp4IntegrityHonesty() throws Exception {
        File tmp = File.createTempFile("camlibre_mp4_", ".mp4");
        try {
            writeFile(tmp, validMp4(256));
            Mp4IntegrityChecker.ValidationResult res = Mp4IntegrityChecker.validateDeepAndroidMedia(tmp);
            assertTrue(res.valid, "Structurally valid MP4 passes");
            assertEquals(Mp4IntegrityChecker.IntegrityLevel.STRUCTURALLY_VALID, res.level,
                    "Desktop JVM must honestly report STRUCTURALLY_VALID, never fake TRACK_AND_SAMPLE_VERIFIED");
        } finally {
            tmp.delete();
        }
    }

    private static void testAsyncFinalizationAndSessionIsolation() throws Exception {
        File root = Files.createTempDirectory("camlibre_m041_async_").toFile();
        RecordingIndexRepository repo = RecordingIndexRepository.createInMemory();
        LocalNvrEngine nvr = new LocalNvrEngine(repo, new File(root, "seg"), new File(root, "tmp"), new File(root, "exp"));
        try {
            nvr.setMaxConcurrentRecordings(2);
            EnvironmentSignals env = new EnvironmentSignals(true, 100, 0, false, true, true, false);
            CameraProfile c1 = new CameraProfile(); c1.id = "a1"; c1.name = "A1"; c1.protocol = CameraProfile.PROTO_RTSP;
            CameraProfile c2 = new CameraProfile(); c2.id = "a2"; c2.name = "A2"; c2.protocol = CameraProfile.PROTO_RTSP;
            nvr.startRecordingSession(c1, true, false, env, new LabSink(null), "", 1000L);
            nvr.startRecordingSession(c2, true, false, env, new LabSink(null), "", 1000L);
            nvr.feedEncodedVideo("a1", h264Idr(), false, 0L, 1000L);
            nvr.feedEncodedVideo("a2", h264Idr(), false, 0L, 1000L);

            Future<SegmentFinalizer.FinalizeResult> fut = nvr.stopRecordingSessionAsync(
                    "a1", RecordingState.TerminationReason.USER_STOPPED, 3000L, null);
            assertTrue(nvr.feedEncodedVideo("a2", h264Idr(), false, 40_000L, 1040L),
                    "Camera a2 continues writing while a1 finalizes asynchronously");
            SegmentFinalizer.FinalizeResult r1 = fut.get(5, TimeUnit.SECONDS);
            assertTrue(r1.success, "Async finalization completed cleanly");
        } finally {
            nvr.shutdown();
            delRec(root);
        }
    }

    private static void testHeadlessSessionReuseNoDuplicates() throws Exception {
        MockRtspServer rtsp = new MockRtspServer(MockRtspServer.Mode.H264_PCMA);
        CameraConnectionManager connMgr = CameraEngine.getInstance().getConnectionManager();
        try {
            CameraProfile cam = new CameraProfile();
            cam.id = "reuse-cam"; cam.name = "Reuse"; cam.protocol = CameraProfile.PROTO_RTSP;
            cam.streamUrl = "rtsp://127.0.0.1:" + rtsp.getPort() + "/stream1";

            CameraSession s1 = connMgr.openOrReuseHeadlessSession(cam, true, null);
            CameraSession s2 = connMgr.openOrReuseHeadlessSession(cam, true, null);
            assertTrue(s1 == s2, "openOrReuseHeadlessSession MUST reuse exact same session without duplicates");
            assertEquals(1, connMgr.getActiveSessionCount(), "Exactly 1 active session");
        } finally {
            connMgr.closeAllSessions();
            rtsp.close();
        }
    }
}
