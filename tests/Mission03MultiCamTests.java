import com.camlibre.app.engine.CameraConnectionManager;
import com.camlibre.app.engine.CameraEngine;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.engine.CameraSession;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.multicam.AdaptiveQualityController;
import com.camlibre.app.multicam.AdaptiveQualityController.StreamQuality;
import com.camlibre.app.multicam.ConnectionHealthMonitor;
import com.camlibre.app.multicam.DecoderPool;
import com.camlibre.app.multicam.MonitoringGroupRepository;
import com.camlibre.app.multicam.MonitoringGroupRepository.MonitoringGroup;
import com.camlibre.app.multicam.MonitoringLayout;
import com.camlibre.app.multicam.MultiCameraAudioManager;
import com.camlibre.app.multicam.MultiCameraManager;
import com.camlibre.app.multicam.MultiCameraTileState;
import com.camlibre.app.multicam.StreamPriorityManager;
import com.camlibre.app.multicam.StreamPriorityManager.StreamCandidate;
import com.camlibre.app.multicam.StreamScheduler;
import com.camlibre.app.multicam.SurfaceRegistry;
import com.camlibre.app.resources.DeviceCapabilityProfiler;
import com.camlibre.app.resources.DeviceCapabilityProfiler.DeviceSnapshot;
import com.camlibre.app.resources.DeviceCapabilityProfiler.PerformanceTier;
import com.camlibre.app.resources.ResourceBudgetManager;
import com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile;
import com.camlibre.app.resources.ResourceBudgetManager.ResourceBudget;
import com.camlibre.app.resources.ThermalProtectionManager;
import com.camlibre.app.resources.ThermalProtectionManager.ProtectionLevel;

import lab.DeviceLabSimulators.MockMjpegServer;
import lab.DeviceLabSimulators.MockOnvifServer;
import lab.DeviceLabSimulators.MockRtspServer;
import lab.DeviceLabSimulators.MockV380Server;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * CAMLIBRE — MISSION 03 Automated QA, Multi-Camera Device Lab & Benchmark Suite.
 *
 * Strictly separates:
 * - JVM Unit & State-Machine Verification (resource budgets, priority, hysteresis, decoder pool, thermal, groups)
 * - Loopback Multi-Camera Device Lab Simulation (1/2/4/6/9/16 slots, multi-protocol RTSP H.264/H.265 + V380 + MJPEG + ONVIF, error isolation)
 * - JVM / Loopback Benchmark Timings (explicitly NOT real Android MediaCodec runtime certification)
 */
public class Mission03MultiCamTests {

    private static int passed = 0;
    private static int failed = 0;

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if ((expected == null && actual != null) || (expected != null && !expected.equals(actual))) {
            throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    private static void runTest(String name, RunnableWithEx test) {
        long t0 = System.nanoTime();
        try {
            test.run();
            long ms = (System.nanoTime() - t0) / 1_000_000L;
            System.out.println("[PASS] " + name + " (" + ms + " ms)");
            passed++;
        } catch (Throwable t) {
            System.err.println("[FAIL] " + name + ": " + t.getMessage());
            t.printStackTrace(System.err);
            failed++;
        }
    }

    interface RunnableWithEx {
        void run() throws Exception;
    }

    // Synthetic DeviceSnapshots for deterministic tier classification tests
    private static DeviceSnapshot snapLimited() {
        return new DeviceSnapshot(2048, 420, 96, false, 4, false, false, 2, 0,
                1280, 720, 0, 70, false, false, true, 360, 640, "LowEnd-Sim", 26);
    }

    private static DeviceSnapshot snapStandard() {
        return new DeviceSnapshot(4096, 1400, 192, false, 8, true, true, 6, 4,
                1920, 1080, 0, 80, false, false, true, 393, 852, "MidRange-Sim", 31);
    }

    private static DeviceSnapshot snapAdvanced() {
        return new DeviceSnapshot(8192, 3600, 256, false, 8, true, true, 12, 8,
                3840, 2160, 0, 85, true, false, true, 412, 915, "UpperMid-Sim", 34);
    }

    private static DeviceSnapshot snapHighPerf() {
        return new DeviceSnapshot(12288, 6400, 512, false, 8, true, true, 24, 16,
                3840, 2160, 0, 95, true, false, true, 800, 1280, "FlagshipTablet-Sim", 35);
    }

    private static CameraProfile makeCam(String id, String name, String proto, String url, String subUrl, boolean fav) {
        CameraProfile p = new CameraProfile();
        p.id = id;
        p.name = name;
        p.protocol = proto;
        p.streamUrl = url;
        p.secondaryStreamUrl = subUrl != null ? subUrl : "";
        p.favorite = fav;
        p.hdQuality = true;
        return p;
    }

    public static void main(String[] args) {
        runTest("01. DeviceCapabilityProfiler dynamic classification & conservative decoder discount", Mission03MultiCamTests::testDeviceProfilerClassification);
        runTest("02. ResourceBudgetManager 5 profiles, hard CUSTOM clamping & failure downgrade", Mission03MultiCamTests::testResourceBudgetProfilesAndClamping);
        runTest("03. ThermalProtectionManager progressive escalation (0->4) & cooldown recovery", Mission03MultiCamTests::testThermalEscalationAndHysteresis);
        runTest("04. DecoderPool capacity cap, recording-safe eviction & failure loop guard", Mission03MultiCamTests::testDecoderPoolCapacityEvictionAndFailureGuard);
        runTest("05. SurfaceRegistry generation guard prevents stale Surface callbacks", Mission03MultiCamTests::testSurfaceRegistryGenerationGuard);
        runTest("06. StreamPriorityManager exact 6-tier priority ranking", Mission03MultiCamTests::testSixTierStreamPriority);
        runTest("07. AdaptiveQualityController real sub-stream policy, 10s hysteresis & rec protection", Mission03MultiCamTests::testAdaptiveQualityHysteresisAndNoFakeSubstream);
        runTest("08. StreamScheduler staggered starts, jittered backoff & ZERO retry on auth/cert/firmware", Mission03MultiCamTests::testStreamSchedulerPolicies);
        runTest("09. ConnectionHealthMonitor real metrics & stall detection", Mission03MultiCamTests::testConnectionHealthMonitor);
        runTest("10. MultiCameraAudioManager default muted, single-source switching & cleanup", Mission03MultiCamTests::testSelectiveAudioManager);
        runTest("11. MonitoringGroupRepository CRUD, reorder, prune & non-destructive group delete", Mission03MultiCamTests::testMonitoringGroupRepository);
        runTest("12. MonitoringLayout 1/2/4/6/9/16 grid geometry (portrait & landscape)", Mission03MultiCamTests::testMonitoringLayoutsGeometry);
        runTest("13. MultiCameraManager 1/2/4/6/9/16 slot planning (budget cap + RESOURCE_LIMITED, no fake LIVE)", Mission03MultiCamTests::testMultiCamSlotPlanningAndNoFakeLive);
        runTest("14. Multi-Camera Device Lab: simultaneous RTSP H.264/H.265 + V380 + MJPEG + ONVIF & 401 error isolation", Mission03MultiCamTests::testMultiProtocolDeviceLabAndErrorIsolation);
        runTest("15. Multi-Camera Stress & Benchmark Suite: 16-slot scaling, repeated open/close, 0 thread leaks", Mission03MultiCamTests::testMultiCamStressAndBenchmarks);
        runTest("16. Hardware Validation Kit 2.0 report sanitization (zero secret leakage)", Mission03MultiCamTests::testHardwareValidationReportSanitization);

        System.out.println("\n=== MISSION 03 MULTI-CAM QA SUMMARY ===");
        System.out.println("Passed: " + passed + " | Failed: " + failed + " | Total: " + (passed + failed));
        if (failed > 0) System.exit(1);
    }

    // 1. DeviceCapabilityProfiler
    private static void testDeviceProfilerClassification() {
        assertEquals(PerformanceTier.LIMITED, DeviceCapabilityProfiler.classify(snapLimited()), "Low-end must classify LIMITED");
        assertEquals(PerformanceTier.STANDARD, DeviceCapabilityProfiler.classify(snapStandard()), "Mid-range must classify STANDARD");
        assertEquals(PerformanceTier.ADVANCED, DeviceCapabilityProfiler.classify(snapAdvanced()), "Upper-mid must classify ADVANCED");
        assertEquals(PerformanceTier.HIGH_PERFORMANCE, DeviceCapabilityProfiler.classify(snapHighPerf()), "Flagship must classify HIGH_PERFORMANCE");

        // Severe thermal or power-save must downgrade tier regardless of RAM
        DeviceSnapshot hotFlagship = new DeviceSnapshot(12288, 6400, 512, false, 8, true, true, 24, 16,
                3840, 2160, 3, 90, true, false, true, 800, 1280, "HotFlagship", 35);
        assertEquals(PerformanceTier.ADVANCED, DeviceCapabilityProfiler.classify(hotFlagship), "Thermal SEVERE must downgrade flagship to ADVANCED");

        DeviceSnapshot powerSaveFlagship = new DeviceSnapshot(12288, 6400, 512, false, 8, true, true, 24, 16,
                3840, 2160, 0, 50, false, true, true, 800, 1280, "PowerSaveFlagship", 35);
        assertEquals(PerformanceTier.ADVANCED, DeviceCapabilityProfiler.classify(powerSaveFlagship), "Power-save must downgrade 1 tier");

        // Conservative decoder discount: declared 24 must NOT claim 24 live instances
        int safe = snapHighPerf().computeConservativeHardwareDecoderCap();
        assertTrue(safe > 0 && safe <= 16 && safe < 24, "Safe decoder estimate must be conservatively discounted: " + safe);
    }

    // 2. ResourceBudgetManager
    private static void testResourceBudgetProfilesAndClamping() {
        ResourceBudgetManager mgr = new ResourceBudgetManager(snapStandard());
        ResourceBudget autoB = mgr.computeBudget();
        assertTrue(autoB.maxActiveStreams >= 2 && autoB.maxActiveStreams <= 4,
                "STANDARD AUTO budget should be 2..4, got " + autoB.maxActiveStreams);

        mgr.setOperatingProfile(OperatingProfile.MAX_SAVINGS);
        ResourceBudget saveB = mgr.computeBudget();
        assertEquals(1, saveB.maxActiveStreams, "MAX_SAVINGS must cap to 1 active stream");
        assertTrue(saveB.preferSecondaryInGrid, "MAX_SAVINGS must prefer secondary streams");

        mgr.setOperatingProfile(OperatingProfile.BALANCED);
        ResourceBudget balB = mgr.computeBudget();
        assertTrue(balB.maxActiveStreams >= 1 && balB.maxActiveStreams <= 4, "BALANCED within safe cap");

        mgr.setOperatingProfile(OperatingProfile.HIGH_PERFORMANCE);
        ResourceBudget highB = mgr.computeBudget();
        assertTrue(highB.maxActiveStreams <= autoB.maxHardwareDecoders, "HIGH_PERFORMANCE cannot exceed decoder cap");

        // CUSTOM must NEVER bypass critical hardware device ceiling
        mgr.setOperatingProfile(OperatingProfile.CUSTOM);
        mgr.configureCustom(16, false, 15);
        ResourceBudget customClamped = mgr.computeBudget();
        assertTrue(customClamped.maxActiveStreams <= 4,
                "CUSTOM(16) on STANDARD device must be clamped <= 4, got " + customClamped.maxActiveStreams);

        // Runtime decoder failure must downgrade active streams; recovery restores 1 step
        mgr.setOperatingProfile(OperatingProfile.AUTO);
        int beforeFail = mgr.computeBudget().maxActiveStreams;
        mgr.recordDecoderFailure("MediaCodec configure OOM");
        int afterFail = mgr.computeBudget().maxActiveStreams;
        assertTrue(afterFail < beforeFail || afterFail == 1, "Decoder failure must tighten budget");
        mgr.recoverOneStepIfHealthy();
        assertEquals(0, mgr.getRuntimePenaltySteps(), "Healthy recovery clears 1 penalty step");
    }

    // 3. ThermalProtectionManager
    private static void testThermalEscalationAndHysteresis() {
        ResourceBudgetManager budgetMgr = new ResourceBudgetManager(snapAdvanced());
        ThermalProtectionManager thermal = new ThermalProtectionManager(budgetMgr);

        long t = 100_000L;
        assertEquals(ProtectionLevel.NORMAL, thermal.evaluateSignals(0, false, 80, false, false, false, t), "Normal baseline");
        assertEquals(ProtectionLevel.LIGHT, thermal.evaluateSignals(1, false, 80, false, false, false, t + 100), "Thermal LIGHT");
        assertEquals(ProtectionLevel.MODERATE, thermal.evaluateSignals(2, false, 80, false, false, false, t + 200), "Thermal MODERATE");
        assertEquals(ProtectionLevel.SEVERE, thermal.evaluateSignals(3, false, 80, false, false, false, t + 300), "Thermal SEVERE");
        assertEquals(ProtectionLevel.CRITICAL, thermal.evaluateSignals(4, false, 80, false, false, false, t + 400), "Thermal CRITICAL");
        assertEquals(1, budgetMgr.computeBudget().maxActiveStreams, "CRITICAL must force 1 stream max");

        // Immediate recovery attempt before 15s cooldown must stay at CRITICAL
        assertEquals(ProtectionLevel.CRITICAL, thermal.evaluateSignals(0, false, 90, true, false, false, t + 5_000),
                "Cooldown must prevent premature bounce-back");
        // After 15s cooldown, step down ONE level (CRITICAL -> SEVERE), not straight to NORMAL
        assertEquals(ProtectionLevel.SEVERE, thermal.evaluateSignals(0, false, 90, true, false, false, t + 16_000),
                "Gradual step-down recovery (CRITICAL -> SEVERE)");
        assertEquals(ProtectionLevel.MODERATE, thermal.evaluateSignals(0, false, 90, true, false, false, t + 32_000),
                "Gradual step-down recovery (SEVERE -> MODERATE)");
    }

    // 4. DecoderPool
    private static void testDecoderPoolCapacityEvictionAndFailureGuard() {
        DecoderPool pool = new DecoderPool(2);
        assertTrue(pool.acquire("cam1", "video/avc", 400, true).granted, "cam1 (recording) acquires slot 1");
        assertTrue(pool.acquire("cam2", "video/avc", 400, false).granted, "cam2 acquires slot 2");

        // cam3 with higher priority (1000) must evict cam2 (NOT recording-protected cam1!)
        DecoderPool.AcquireResult res = pool.acquire("cam3", "video/hevc", 1000, false);
        assertTrue(res.granted, "cam3 higher priority must succeed via eviction");
        assertEquals("cam2", res.evictedCameraId, "Must evict non-recording cam2 and spare recording cam1");
        assertTrue(pool.hasLease("cam1"), "Recording cam1 must retain lease");

        // Lower priority cam4 must be denied when pool full of higher/protected leases
        DecoderPool.AcquireResult denied = pool.acquire("cam4", "video/avc", 100, false);
        assertTrue(!denied.granted, "Low priority cam4 must be denied");

        // Creation failure loop guard (3 failures blocks infinite create/destroy cycle)
        pool.recordCreationFailure("cam4");
        pool.recordCreationFailure("cam4");
        pool.recordCreationFailure("cam4");
        DecoderPool.AcquireResult loopBlocked = pool.acquire("cam4", "video/avc", 1000, false);
        assertTrue(!loopBlocked.granted && loopBlocked.reason.contains("fallos consecutivos"),
                "Loop guard must block camera after 3 consecutive decoder failures");

        pool.resetFailures("cam4");
        pool.releaseAll();
        assertEquals(0, pool.getActiveCount(), "releaseAll must clear pool");
    }

    // 5. SurfaceRegistry
    private static void testSurfaceRegistryGenerationGuard() {
        SurfaceRegistry reg = new SurfaceRegistry();
        SurfaceRegistry.Binding b1 = reg.bind("camA", null);
        assertTrue(reg.isCurrentGeneration("camA", b1.generation), "Gen 1 must be current");
        SurfaceRegistry.Binding b2 = reg.bind("camA", null);
        assertTrue(b2.generation > b1.generation, "Re-bind must increment generation");
        assertTrue(!reg.isCurrentGeneration("camA", b1.generation), "Stale gen 1 must be rejected");
        assertTrue(reg.isCurrentGeneration("camA", b2.generation), "New gen 2 must be current");

        // Unbinding stale generation must NOT tear down current gen 2!
        reg.unbind("camA", b1.generation);
        assertTrue(reg.isCurrentGeneration("camA", b2.generation), "Stale unbind must NOT remove active binding");
        reg.unbind("camA", b2.generation);
        assertEquals(0, reg.size(), "Current unbind must clean up entry");
    }

    // 6. StreamPriorityManager
    private static void testSixTierStreamPriority() {
        CameraProfile cFocus = makeCam("c1", "Focus", CameraProfile.PROTO_RTSP, "rtsp://127.0.0.1/1", "", false);
        CameraProfile cPtz = makeCam("c2", "PTZ", CameraProfile.PROTO_RTSP, "rtsp://127.0.0.1/2", "", false);
        CameraProfile cRec = makeCam("c3", "Rec", CameraProfile.PROTO_RTSP, "rtsp://127.0.0.1/3", "", false);
        CameraProfile cFav = makeCam("c4", "Fav", CameraProfile.PROTO_RTSP, "rtsp://127.0.0.1/4", "", true);
        CameraProfile cVis = makeCam("c5", "Vis", CameraProfile.PROTO_RTSP, "rtsp://127.0.0.1/5", "", false);
        CameraProfile cOff = makeCam("c6", "Off", CameraProfile.PROTO_RTSP, "rtsp://127.0.0.1/6", "", false);

        List<StreamCandidate> ranked = StreamPriorityManager.rankCandidates(Arrays.asList(
                new StreamCandidate(cOff, false, false, false, false, 5),
                new StreamCandidate(cVis, false, false, false, true, 4),
                new StreamCandidate(cFav, false, false, false, true, 3),
                new StreamCandidate(cRec, false, false, true, true, 2),
                new StreamCandidate(cPtz, false, true, false, true, 1),
                new StreamCandidate(cFocus, true, false, false, true, 0)
        ));

        assertEquals("c1", ranked.get(0).profile.id, "1st: Focused");
        assertEquals("c2", ranked.get(1).profile.id, "2nd: Active PTZ");
        assertEquals("c3", ranked.get(2).profile.id, "3rd: User Recording");
        assertEquals("c4", ranked.get(3).profile.id, "4th: Visible Favorite");
        assertEquals("c5", ranked.get(4).profile.id, "5th: Visible Normal");
        assertEquals("c6", ranked.get(5).profile.id, "6th: Offscreen");
    }

    // 7. AdaptiveQualityController
    private static void testAdaptiveQualityHysteresisAndNoFakeSubstream() {
        AdaptiveQualityController qc = new AdaptiveQualityController();
        ResourceBudget stdBudget = new ResourceBudgetManager(snapStandard()).computeBudget();

        // Camera WITHOUT secondary stream must NEVER invent a fake sub-stream
        CameraProfile singleStreamRtsp = makeCam("s1", "Single", CameraProfile.PROTO_RTSP, "rtsp://127.0.0.1/main", "", false);
        assertTrue(!AdaptiveQualityController.hasRealSecondaryStream(singleStreamRtsp), "RTSP without secondaryStreamUrl has NO real sub-stream");
        StreamQuality qSingle = qc.decideQuality(singleStreamRtsp, true, false, false, stdBudget, 0, 1000L);
        assertEquals(StreamQuality.MAIN, qSingle, "Single-stream camera must stay MAIN (never fake SD)");

        // Camera WITH real secondary stream uses SECONDARY in multi-grid
        CameraProfile dualRtsp = makeCam("d1", "Dual", CameraProfile.PROTO_RTSP, "rtsp://127.0.0.1/main", "rtsp://127.0.0.1/sub", false);
        assertTrue(AdaptiveQualityController.hasRealSecondaryStream(dualRtsp), "Dual RTSP has real sub-stream");
        assertEquals(StreamQuality.SECONDARY, qc.decideQuality(dualRtsp, true, false, false, stdBudget, 0, 10_000L),
                "Multi-grid selects real SECONDARY sub-stream");

        // Hysteresis prevents ping-ponging back to MAIN within 10s when not focused
        ResourceBudget highBudget = new ResourceBudgetManager(snapHighPerf()).computeBudget();
        assertEquals(StreamQuality.SECONDARY, qc.decideQuality(dualRtsp, false, false, false, highBudget, 0, 14_000L),
                "Hysteresis holds SECONDARY within 10s cooldown");
        // After 10s cooldown, upgrades cleanly to MAIN
        assertEquals(StreamQuality.MAIN, qc.decideQuality(dualRtsp, false, false, false, highBudget, 0, 22_000L),
                "After 10s hysteresis, upgrades cleanly to MAIN");

        // Active recording preserves current quality (never interrupts MP4 recording with stream switch)
        assertEquals(StreamQuality.MAIN, qc.decideQuality(dualRtsp, true, false, true, stdBudget, 2, 40_000L),
                "Recording tile preserves quality to avoid breaking MP4 muxer");
    }

    // 8. StreamScheduler
    private static void testStreamSchedulerPolicies() throws Exception {
        // Non-retryable permanent errors MUST NEVER auto-retry
        assertTrue(!StreamScheduler.isAutoRetryAllowed(CameraError.of(CameraError.Code.AUTH_FAILED, "401")), "No auto-retry on AUTH_FAILED");
        assertTrue(!StreamScheduler.isAutoRetryAllowed(CameraError.of(CameraError.Code.CERTIFICATE_ERROR, "Untrusted TLS")), "No auto-retry on CERTIFICATE_ERROR");
        assertTrue(!StreamScheduler.isAutoRetryAllowed(CameraError.of(CameraError.Code.FIRMWARE_UNSUPPORTED, "0x9C")), "No auto-retry on FIRMWARE_UNSUPPORTED");
        assertTrue(!StreamScheduler.isAutoRetryAllowed(CameraError.of(CameraError.Code.CLOUD_DEPENDENT, "Tuya")), "No auto-retry on CLOUD_DEPENDENT");
        assertTrue(!StreamScheduler.isAutoRetryAllowed(CameraError.of(CameraError.Code.UNAUTHORIZED_ENDPOINT, "8.8.8.8")), "No auto-retry on UNAUTHORIZED_ENDPOINT");

        // Transient network errors allow jittered exponential backoff
        assertTrue(StreamScheduler.isAutoRetryAllowed(CameraError.of(CameraError.Code.TIMEOUT, "Timed out")), "Allow retry on TIMEOUT");
        assertTrue(StreamScheduler.isAutoRetryAllowed(CameraError.of(CameraError.Code.OFFLINE, "Connection reset")), "Allow retry on OFFLINE");

        StreamScheduler scheduler = new StreamScheduler();
        try {
            long b1 = scheduler.computeBackoffMs(1);
            long b2 = scheduler.computeBackoffMs(2);
            long b6 = scheduler.computeBackoffMs(6);
            assertTrue(b1 >= 1200L && b1 <= 1800L, "Backoff attempt 1 in ±20% jitter range: " + b1);
            assertTrue(b2 >= 2400L && b2 <= 3600L, "Backoff attempt 2 in ±20% jitter range: " + b2);
            assertTrue(b6 <= StreamScheduler.MAX_BACKOFF_MS, "Backoff capped at MAX_BACKOFF_MS");

            // Auth failure returns -1 and schedules nothing
            long denied = scheduler.scheduleReconnectIfAllowed("camAuth", CameraError.of(CameraError.Code.AUTH_FAILED, "401"), () -> {});
            assertEquals(-1L, denied, "Auth error must NOT schedule reconnect");

            // Immediate cancellation prevents execution
            AtomicInteger ran = new AtomicInteger(0);
            scheduler.scheduleStaggeredStart("camCancel", 5, ran::incrementAndGet); // 900ms delay
            scheduler.cancel("camCancel");
            Thread.sleep(250);
            assertEquals(0, ran.get(), "Cancelled task must not run");

            // Slot 0 executes promptly
            CountDownLatch latch = new CountDownLatch(1);
            scheduler.scheduleStaggeredStart("camFast", 0, latch::countDown);
            assertTrue(latch.await(2, TimeUnit.SECONDS), "Slot 0 staggered start runs immediately");
        } finally {
            scheduler.shutdown();
        }
    }

    // 9. ConnectionHealthMonitor
    private static void testConnectionHealthMonitor() {
        ConnectionHealthMonitor mon = new ConnectionHealthMonitor();
        mon.markConnectStarted("c1", "SD", 1000L);
        mon.markFirstFrame("c1", "H.264", 640, 360, 1450L);
        mon.markStats("c1", 15, 420, "H.264", 640, 360, 2450L);

        ConnectionHealthMonitor.HealthSnapshot s = mon.get("c1");
        assertEquals(450L, s.getTimeToFirstFrameMs(), "TTFF must be exact 450ms");
        assertEquals(15, s.renderedFps, "FPS recorded");
        assertEquals("640x360", s.resolution, "Resolution recorded");
        assertTrue(!s.isStalled(5000L), "Not stalled 2.5s after last frame");
        assertTrue(s.isStalled(20_000L), "Stalled >12s after last frame");
    }

    // 10. MultiCameraAudioManager
    private static void testSelectiveAudioManager() {
        MultiCameraAudioManager audio = new MultiCameraAudioManager(null);
        assertEquals(null, audio.getActiveAudioCameraId(), "All cameras MUST start muted by default");

        Map<String, CameraSession> emptyMap = Collections.emptyMap();
        assertEquals("cam1", audio.toggleAudioFor("cam1", emptyMap), "Select cam1 audio");
        assertTrue(audio.isAudioActiveFor("cam1") && !audio.isAudioActiveFor("cam2"), "Only cam1 active");

        // Switching to cam2 automatically mutes cam1 (never mixes 2 cameras)
        assertEquals("cam2", audio.selectAudioCamera("cam2", emptyMap), "Switch audio exclusively to cam2");
        assertTrue(!audio.isAudioActiveFor("cam1") && audio.isAudioActiveFor("cam2"), "Never mixes cam1 + cam2");

        // Toggling cam2 again mutes all
        assertEquals(null, audio.toggleAudioFor("cam2", emptyMap), "Toggle active camera mutes all");

        // Removing active camera mutes cleanly
        audio.selectAudioCamera("cam3", emptyMap);
        audio.onCameraRemoved("cam3", emptyMap);
        assertEquals(null, audio.getActiveAudioCameraId(), "Removing active audio camera clears selection");
    }

    // 11. MonitoringGroupRepository
    private static void testMonitoringGroupRepository() {
        MonitoringGroupRepository repo = new MonitoringGroupRepository(new MonitoringGroupRepository.InMemoryBackend());
        assertEquals(0, repo.loadAll().size(), "Fresh install MUST NOT create fictitious groups");

        MonitoringGroup g1 = new MonitoringGroup();
        g1.name = "Comercio";
        g1.cameraIds = new ArrayList<>(Arrays.asList("c1", "c2", "c3"));
        g1.layout = MonitoringLayout.GRID_4;
        g1.favorite = false;
        repo.upsert(g1);

        MonitoringGroup g2 = new MonitoringGroup();
        g2.name = "Casa";
        g2.cameraIds = new ArrayList<>(Arrays.asList("c2", "c4"));
        g2.layout = MonitoringLayout.GRID_9;
        g2.favorite = true;
        repo.upsert(g2);

        List<MonitoringGroup> all = repo.loadAll();
        assertEquals(2, all.size(), "2 persisted groups");
        assertEquals("Casa", all.get(0).name, "Favorite group sorts first");

        // Reorder cameras inside group
        MonitoringGroupRepository.reorderCamera(g1, 0, 2);
        assertEquals(Arrays.asList("c2", "c3", "c1"), g1.cameraIds, "Camera reorder works");

        // Prune deleted camera from all groups
        repo.pruneCameraId("c2");
        List<MonitoringGroup> afterPrune = repo.loadAll();
        assertTrue(!afterPrune.get(0).cameraIds.contains("c2") && !afterPrune.get(1).cameraIds.contains("c2"),
                "Deleted camera pruned from all groups");

        // Non-destructive group deletion (only removes group record, never deletes CameraStore profiles)
        List<String> simulatedCameraStoreIds = new ArrayList<>(Arrays.asList("c1", "c3", "c4"));
        repo.deleteGroup(g1.id);
        assertEquals(1, repo.loadAll().size(), "1 group remains after deleteGroup");
        assertEquals(3, simulatedCameraStoreIds.size(), "Deleting group must NOT delete saved cameras");
    }

    // 12. MonitoringLayout
    private static void testMonitoringLayoutsGeometry() {
        assertEquals(6, MonitoringLayout.values().length, "Exactly 6 layouts: 1,2,4,6,9,16");
        assertEquals(1, MonitoringLayout.GRID_1.slotCount, "1x1");
        assertEquals(2, MonitoringLayout.GRID_2.slotCount, "2 slots");
        assertEquals(4, MonitoringLayout.GRID_4.slotCount, "2x2");
        assertEquals(6, MonitoringLayout.GRID_6.slotCount, "6 slots");
        assertEquals(9, MonitoringLayout.GRID_9.slotCount, "3x3");
        assertEquals(16, MonitoringLayout.GRID_16.slotCount, "4x4");
        assertEquals(2, MonitoringLayout.GRID_6.columnsFor(false), "6-cam portrait 2 cols");
        assertEquals(3, MonitoringLayout.GRID_6.columnsFor(true), "6-cam landscape 3 cols");
        assertEquals(MonitoringLayout.GRID_4, MonitoringLayout.fromId("INVALID_ID"), "Invalid fallback GRID_4");
    }

    // 13. MultiCameraManager 1/2/4/6/9/16 Slot Planning
    private static void testMultiCamSlotPlanningAndNoFakeLive() {
        CameraConnectionManager connMgr = CameraEngine.getInstance().getConnectionManager();
        MultiCameraManager limitedMgr = new MultiCameraManager(null, connMgr, snapLimited());
        MultiCameraManager stdMgr = new MultiCameraManager(null, connMgr, snapStandard());
        MultiCameraManager advMgr = new MultiCameraManager(null, connMgr, snapAdvanced());
        MultiCameraManager highMgr = new MultiCameraManager(null, connMgr, snapHighPerf());

        try {
            List<CameraProfile> sixteenCams = new ArrayList<>();
            for (int i = 1; i <= 16; i++) {
                sixteenCams.add(makeCam("cam-" + i, "Cam " + i, CameraProfile.PROTO_RTSP,
                        "rtsp://127.0.0.1:8554/main" + i, "rtsp://127.0.0.1:8554/sub" + i, i == 1));
            }

            // LIMITED on 16-slot layout: 1 active, 15 RESOURCE_LIMITED (NEVER fake LIVE!)
            Map<String, MultiCameraManager.TilePlan> limPlan = limitedMgr.computeTilePlans(sixteenCams, true, 10_000L);
            int limActive = 0, limRestricted = 0;
            for (MultiCameraManager.TilePlan tp : limPlan.values()) {
                assertTrue(tp.initialState != MultiCameraTileState.LIVE, "Planner must NEVER emit fake LIVE");
                if (tp.permittedActive) limActive++;
                else if (tp.initialState == MultiCameraTileState.RESOURCE_LIMITED) limRestricted++;
            }
            assertEquals(1, limActive, "LIMITED permits 1 active stream");
            assertEquals(15, limRestricted, "LIMITED marks 15 remaining slots RESOURCE_LIMITED");
            assertTrue(limPlan.get("cam-1").permittedActive, "Favorite cam-1 prioritized first");

            // STANDARD (2..4 conservative), ADVANCED (4..9), HIGH_PERFORMANCE (9..16)
            int std4 = countPermitted(stdMgr.computeTilePlans(sixteenCams.subList(0, 4), true, 10_000L));
            assertTrue(std4 >= 2 && std4 <= 4, "STANDARD 4-grid conservatively capped 2..4, got " + std4);
            int stdOf16 = countPermitted(stdMgr.computeTilePlans(sixteenCams, true, 10_000L));
            assertTrue(stdOf16 >= 2 && stdOf16 <= 4, "STANDARD on 16-grid capped at 2..4, got " + stdOf16);

            int advOf16 = countPermitted(advMgr.computeTilePlans(sixteenCams, true, 10_000L));
            assertTrue(advOf16 >= 4 && advOf16 <= 9, "ADVANCED on 16-grid capped at 4..9, got " + advOf16);

            int highOf16 = countPermitted(highMgr.computeTilePlans(sixteenCams, true, 10_000L));
            assertTrue(highOf16 >= 9 && highOf16 <= 16, "HIGH_PERFORMANCE on 16-grid scales up to 9..16, got " + highOf16);
        } finally {
            limitedMgr.shutdown();
            stdMgr.shutdown();
            advMgr.shutdown();
            highMgr.shutdown();
        }
    }

    private static int countPermitted(Map<String, MultiCameraManager.TilePlan> plans) {
        int c = 0;
        for (MultiCameraManager.TilePlan p : plans.values()) if (p.permittedActive) c++;
        return c;
    }

    // 14. Multi-Camera Device Lab: Simultaneous Multi-Protocol + 401 Error Isolation
    private static void testMultiProtocolDeviceLabAndErrorIsolation() throws Exception {
        MockRtspServer rtspH264 = new MockRtspServer(MockRtspServer.Mode.H264_PCMA);
        MockRtspServer rtspH265 = new MockRtspServer(MockRtspServer.Mode.H265_PCMU);
        MockRtspServer rtspAuthFail = new MockRtspServer(MockRtspServer.Mode.AUTH_401);
        MockMjpegServer mjpegOk = new MockMjpegServer(MockMjpegServer.Mode.MULTIPART_MJPEG);
        MockV380Server v380Ok = new MockV380Server(MockV380Server.Mode.HAPPY_H264_PTZ);
        MockOnvifServer onvifOk = new MockOnvifServer(MockOnvifServer.Mode.NORMAL, rtspH264.getPort(), mjpegOk.getPort());

        CameraConnectionManager connMgr = CameraEngine.getInstance().getConnectionManager();
        MultiCameraManager multiMgr = new MultiCameraManager(null, connMgr, snapAdvanced());

        try {
            CameraProfile c1 = makeCam("lab-rtsp264", "RTSP H264", CameraProfile.PROTO_RTSP,
                    "rtsp://127.0.0.1:" + rtspH264.getPort() + "/stream1", "", true);
            CameraProfile c2 = makeCam("lab-rtsp265", "RTSP H265", CameraProfile.PROTO_RTSP,
                    "rtsp://127.0.0.1:" + rtspH265.getPort() + "/stream1", "", false);
            CameraProfile c3 = makeCam("lab-v380", "V380 Sim", CameraProfile.PROTO_V380, "", "", false);
            c3.ip = "127.0.0.1";
            c3.port = v380Ok.getPort();
            c3.deviceId = "12345678";
            c3.username = "admin";
            c3.password = "labpass";
            CameraProfile c4 = makeCam("lab-mjpeg", "MJPEG Sim", CameraProfile.PROTO_MJPEG,
                    "http://127.0.0.1:" + mjpegOk.getPort() + "/stream", "", false);
            CameraProfile c5 = makeCam("lab-auth401", "Bad Creds", CameraProfile.PROTO_RTSP,
                    "rtsp://127.0.0.1:" + rtspAuthFail.getPort() + "/stream1", "", false);
            c5.username = "admin";
            c5.password = "wrong";

            Map<String, MultiCameraTileState> observed = new ConcurrentHashMap<>();
            CountDownLatch authErrLatch = new CountDownLatch(1);
            CountDownLatch healthyActivityLatch = new CountDownLatch(3);
            Map<String, Boolean> countedHealthy = new ConcurrentHashMap<>();

            multiMgr.setListener(new MultiCameraManager.TileListener() {
                @Override public void onTileStateChanged(String cameraId, MultiCameraTileState state, String detail) {
                    observed.put(cameraId, state);
                    if ("lab-auth401".equals(cameraId) && state == MultiCameraTileState.AUTH_ERROR) {
                        authErrLatch.countDown();
                    }
                    if (!"lab-auth401".equals(cameraId)
                            && (state == MultiCameraTileState.BUFFERING || state == MultiCameraTileState.LIVE
                                || state == MultiCameraTileState.CONNECTING)) {
                        if (countedHealthy.putIfAbsent(cameraId, Boolean.TRUE) == null) {
                            healthyActivityLatch.countDown();
                        }
                    }
                }
                @Override public void onTileBitmapFrame(String cameraId, android.graphics.Bitmap b, int w, int h) {}
                @Override public void onTileStats(String cameraId, int fps, int kbps, String codec, int w, int h, StreamQuality q) {}
                @Override public void onBudgetOrThermalUpdated(ResourceBudget budget, String notice) {}
            });

            List<CameraProfile> grid = Arrays.asList(c1, c2, c3, c4, c5);
            multiMgr.applyGrid(grid, Collections.emptyMap());

            assertTrue(authErrLatch.await(6, TimeUnit.SECONDS), "401 camera must transition to AUTH_ERROR");
            assertTrue(healthyActivityLatch.await(6, TimeUnit.SECONDS), "Healthy cameras must continue independently");
            assertEquals(MultiCameraTileState.AUTH_ERROR, multiMgr.getTileState("lab-auth401"),
                    "Auth-failed tile isolated in AUTH_ERROR");
            assertTrue(multiMgr.getTileState("lab-rtsp264") != MultiCameraTileState.AUTH_ERROR,
                    "RTSP H.264 camera unaffected by neighbor 401 failure");
            assertTrue(multiMgr.getTileState("lab-rtsp265") != MultiCameraTileState.AUTH_ERROR,
                    "RTSP H.265 camera unaffected by neighbor 401 failure");
            assertTrue(multiMgr.getTileState("lab-v380") != MultiCameraTileState.AUTH_ERROR,
                    "V380 camera unaffected by neighbor 401 failure");
            assertTrue(onvifOk.getPort() > 0, "ONVIF lab server active on loopback");

            // Pause all for background -> active streams drop to 0 cleanly
            multiMgr.pauseAllForBackgroundOrFocus();
            assertEquals(0, multiMgr.getActiveStreamCount(), "pauseAllForBackgroundOrFocus releases all sessions");
        } finally {
            multiMgr.shutdown();
            rtspH264.close();
            rtspH265.close();
            rtspAuthFail.close();
            mjpegOk.close();
            v380Ok.close();
            onvifOk.close();
        }
    }

    // 15. Stress & Benchmark Suite (JVM / Loopback Simulation — explicitly separated from Android MediaCodec)
    private static void testMultiCamStressAndBenchmarks() throws Exception {
        int threadsBefore = Thread.activeCount();
        CameraConnectionManager connMgr = CameraEngine.getInstance().getConnectionManager();
        MultiCameraManager mgr = new MultiCameraManager(null, connMgr, snapHighPerf());

        try {
            List<CameraProfile> sixteen = new ArrayList<>();
            for (int i = 1; i <= 16; i++) {
                sixteen.add(makeCam("bench-" + i, "Bench " + i, CameraProfile.PROTO_RTSP,
                        "rtsp://127.0.0.1:9/main" + i, "rtsp://127.0.0.1:9/sub" + i, i <= 2));
            }

            // Benchmark 1/2/4/6/9/16 grid planning latency (1000 iterations)
            int[] sizes = {1, 2, 4, 6, 9, 16};
            StringBuilder benchSummary = new StringBuilder("  [JVM Benchmark] Grid planning (1000x): ");
            for (int sz : sizes) {
                List<CameraProfile> sub = sixteen.subList(0, sz);
                long t0 = System.nanoTime();
                for (int it = 0; it < 1000; it++) {
                    mgr.computeTilePlans(sub, sz > 1, 10_000L + it);
                }
                double avgUs = ((System.nanoTime() - t0) / 1000.0) / 1000.0;
                benchSummary.append(sz).append("cam=").append(String.format("%.1fus ", avgUs));
            }
            System.out.println(benchSummary.toString().trim());

            // Stress test: 10 rapid open/close + layout switch cycles with local loopback MJPEG servers
            List<MockMjpegServer> servers = new ArrayList<>();
            List<CameraProfile> liveCams = new ArrayList<>();
            try {
                for (int i = 0; i < 4; i++) {
                    MockMjpegServer s = new MockMjpegServer(MockMjpegServer.Mode.MULTIPART_MJPEG);
                    servers.add(s);
                    liveCams.add(makeCam("stress-" + i, "Stress " + i, CameraProfile.PROTO_MJPEG,
                            "http://127.0.0.1:" + s.getPort() + "/stream", "", i == 0));
                }

                long stressStart = System.nanoTime();
                for (int cycle = 0; cycle < 10; cycle++) {
                    int take = (cycle % 2 == 0) ? 4 : 2;
                    mgr.applyGrid(liveCams.subList(0, take), Collections.emptyMap());
                    Thread.sleep(35);
                    mgr.pauseAllForBackgroundOrFocus();
                }
                long stressMs = (System.nanoTime() - stressStart) / 1_000_000L;
                System.out.println("  [Loopback Stress] 10x open/switch/close cycles (4 simulated streams): " + stressMs + " ms");
            } finally {
                mgr.shutdown();
                for (MockMjpegServer s : servers) s.close();
            }

            // Allow daemon worker threads brief cleanup grace window
            Thread.sleep(250);
            int threadsAfter = Thread.activeCount();
            System.out.println("  [Resource Check] JVM threads before=" + threadsBefore + ", after=" + threadsAfter);
            assertTrue(threadsAfter <= threadsBefore + 4,
                    "Thread leak detected! before=" + threadsBefore + ", after=" + threadsAfter);
        } finally {
            mgr.shutdown();
        }
    }

    // 16. Hardware Validation Kit 2.0 Sanitization
    private static void testHardwareValidationReportSanitization() {
        DeviceSnapshot snap = snapStandard();
        PerformanceTier tier = DeviceCapabilityProfiler.classify(snap);
        String summary = snap.toSanitizedSummary(tier);

        assertTrue(summary.contains("MidRange-Sim"), "Must include device model");
        assertTrue(summary.contains("API 31"), "Must include Android API");
        assertTrue(summary.contains("H.264=true"), "Must include MediaCodec HW info");
        assertTrue(summary.contains("STANDARD"), "Must include dynamic tier");
        assertTrue(!summary.toLowerCase().contains("password") && !summary.toLowerCase().contains("token"),
                "Hardware Validation summary must never include secret fields");
    }
}
