import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.engine.CameraConnectionManager;
import com.camlibre.app.engine.CameraEngine;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.protocol.onvif.OnvifXmlSecurity;
import com.camlibre.app.security.SecureCredentialCipher;
import com.camlibre.app.storage.AppPreferences;
import com.camlibre.app.storage.CameraOrganizer;
import com.camlibre.app.storage.CameraStore;
import com.camlibre.app.storage.PreviewCacheManager;
import com.camlibre.app.storage.RecordingsRepository;
import com.camlibre.app.storage.RecordingsRepository.MediaFilter;
import com.camlibre.app.storage.RecordingsRepository.MediaItem;
import com.camlibre.app.storage.RecordingsRepository.MediaSort;
import com.camlibre.app.ui.design.PtzControlView;
import com.camlibre.app.ui.design.ThemeManager;
import com.camlibre.app.ui.design.ThemeManager.Palette;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/**
 * Mission 02 Comprehensive UI/UX, Accessibility, i18n, Storage, Organization,
 * Security, and Performance QA Suite (12 focused high-signal suites).
 */
public class Mission02UiUxTests {

    private static int passedCount = 0;

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    private static void pass(String name) {
        passedCount++;
        System.out.println("[OK] " + name);
    }

    public static void main(String[] args) throws Exception {
        testDesignSystemWcag22ContrastDarkAndLight();
        testLocalizationParityEnAndEs();
        testAppPreferencesPersistenceAndDefaults();
        testCameraOrganizerSearchFavoritesLocationsPrivacy();
        testCameraProfileV120MigrationAndLosslessBackwardCompat();
        testPreviewCacheBoundsQuotaAndPrivacyCleanup();
        testRecordingsRepositoryFilterSortMetadataAndSafeDeletionGuard();
        testCapabilitiesGateControlsAccurately();
        testErrorTaxonomyGuidanceAndNoAuthAutoRetry();
        testPtzSafetyTimeoutAndNoDuplicateSession();
        testManifestSecurityAndAdaptiveIconResources();
        testMission02PerformanceAndMemoryBaseline();

        System.out.println("\nALL " + passedCount + " MISSION 02 UI/UX QA TEST SUITES PASSED!");
    }

    private static void verifyPaletteWcagAA(String name, Palette p) {
        double cTextBg = ThemeManager.contrastRatio(p.textPrimary, p.background);
        double cTextSurf = ThemeManager.contrastRatio(p.textPrimary, p.surface);
        double cSubBg = ThemeManager.contrastRatio(p.textSecondary, p.background);
        double cSubSurf = ThemeManager.contrastRatio(p.textSecondary, p.surface);
        double cPrimaryBtn = ThemeManager.contrastRatio(p.onPrimary, p.primary);
        double cPrimarySurf = ThemeManager.contrastRatio(p.primary, p.surface);
        double cSuccessSurf = ThemeManager.contrastRatio(p.success, p.surface);
        double cWarningSurf = ThemeManager.contrastRatio(p.warning, p.surface);
        double cErrorSurf = ThemeManager.contrastRatio(p.error, p.surface);

        assertTrue(cTextBg >= 7.0, name + " textPrimary/bg < 7.0: " + cTextBg);
        assertTrue(cTextSurf >= 7.0, name + " textPrimary/surface < 7.0: " + cTextSurf);
        assertTrue(cSubBg >= 4.5, name + " textSecondary/bg < 4.5: " + cSubBg);
        assertTrue(cSubSurf >= 4.5, name + " textSecondary/surface < 4.5: " + cSubSurf);
        assertTrue(cPrimaryBtn >= 4.5, name + " onPrimary/primary < 4.5: " + cPrimaryBtn);
        assertTrue(cPrimarySurf >= 4.5, name + " primary/surface < 4.5: " + cPrimarySurf);
        assertTrue(cSuccessSurf >= 4.5, name + " success/surface < 4.5: " + cSuccessSurf);
        assertTrue(cWarningSurf >= 4.5, name + " warning/surface < 4.5: " + cWarningSurf);
        assertTrue(cErrorSurf >= 4.5, name + " error/surface < 4.5: " + cErrorSurf);
        System.out.printf("   [WCAG 2.2 AA] %s -> Text/Surf=%.2f:1 | Sub/Surf=%.2f:1 | Btn=%.2f:1 | Err=%.2f:1%n",
                name, cTextSurf, cSubSurf, cPrimaryBtn, cErrorSurf);
    }

    private static void testDesignSystemWcag22ContrastDarkAndLight() {
        verifyPaletteWcagAA("DARK_PALETTE", ThemeManager.DARK_PALETTE);
        verifyPaletteWcagAA("LIGHT_PALETTE", ThemeManager.LIGHT_PALETTE);
        pass("testDesignSystemWcag22ContrastDarkAndLight");
    }

    private static void testLocalizationParityEnAndEs() throws Exception {
        File enFile = new File("app/src/main/res/values/strings.xml");
        File esFile = new File("app/src/main/res/values-es/strings.xml");
        assertTrue(enFile.exists() && esFile.exists(), "Both EN and ES strings.xml must exist");

        Document enDoc = OnvifXmlSecurity.parseSafeXml(Files.readAllBytes(enFile.toPath()));
        Document esDoc = OnvifXmlSecurity.parseSafeXml(Files.readAllBytes(esFile.toPath()));

        Set<String> enStrings = extractNamedKeys(enDoc, "string");
        Set<String> esStrings = extractNamedKeys(esDoc, "string");
        Set<String> enPlurals = extractNamedKeys(enDoc, "plurals");
        Set<String> esPlurals = extractNamedKeys(esDoc, "plurals");

        assertTrue(enStrings.size() >= 140, "Expected rich localization catalog, got " + enStrings.size());
        assertTrue(enStrings.equals(esStrings), "EN and ES <string> keys must match 100%");
        assertTrue(enPlurals.size() >= 3 && enPlurals.equals(esPlurals), "EN and ES <plurals> keys must match 100%");
        pass("testLocalizationParityEnAndEs");
    }

    private static Set<String> extractNamedKeys(Document doc, String tag) {
        Set<String> keys = new HashSet<>();
        for (Element el : OnvifXmlSecurity.findElementsByLocalName(doc, tag)) {
            String name = el.getAttribute("name");
            assertTrue(name != null && !name.trim().isEmpty(), "Empty resource name in " + tag);
            if ("string".equals(tag)) {
                assertTrue(!el.getTextContent().trim().isEmpty(), "Empty string value for key: " + name);
            }
            keys.add(name);
        }
        return keys;
    }

    private static void testAppPreferencesPersistenceAndDefaults() {
        AppPreferences.InMemoryBackend backend = new AppPreferences.InMemoryBackend();
        AppPreferences prefs = new AppPreferences(backend);

        // Verify privacy-first safe defaults
        assertTrue(prefs.getThemeMode() == AppPreferences.ThemeMode.DARK, "Default theme should be DARK");
        assertTrue(prefs.getCameraViewMode() == AppPreferences.CameraViewMode.CARDS, "Default view should be CARDS");
        assertTrue(prefs.isStartAudioMuted(), "Audio should start muted by default");
        assertTrue(prefs.isKeepScreenOn(), "Keep screen on should default true");
        assertTrue(prefs.isSafeAutoReconnect(), "Safe auto-reconnect should default true");
        assertTrue(prefs.isPreviewsEnabled(), "Previews should default true");
        assertTrue(!prefs.isAppLockEnabled(), "App lock should default false");

        // Mutate & verify persistence via fresh wrapper
        prefs.setThemeMode(AppPreferences.ThemeMode.LIGHT);
        prefs.setCameraViewMode(AppPreferences.CameraViewMode.COMPACT);
        prefs.setSortOrder(AppPreferences.SortOrder.LOCATION);
        prefs.setReducedMotion(true);
        prefs.setDefaultHdQuality(false);
        prefs.setStartAudioMuted(false);
        prefs.setAutoFullscreenLandscape(false);
        prefs.setKeepScreenOn(false);
        prefs.setSafeAutoReconnect(false);
        prefs.setPreviewsEnabled(false);
        prefs.setAppLockEnabled(true);

        AppPreferences reloaded = new AppPreferences(backend);
        assertTrue(reloaded.getThemeMode() == AppPreferences.ThemeMode.LIGHT, "ThemeMode not persisted");
        assertTrue(reloaded.getCameraViewMode() == AppPreferences.CameraViewMode.COMPACT, "CameraViewMode not persisted");
        assertTrue(reloaded.getSortOrder() == AppPreferences.SortOrder.LOCATION, "SortOrder not persisted");
        assertTrue(reloaded.isReducedMotion(), "ReducedMotion not persisted");
        assertTrue(!reloaded.isDefaultHdQuality(), "DefaultHdQuality not persisted");
        assertTrue(!reloaded.isStartAudioMuted(), "StartAudioMuted not persisted");
        assertTrue(!reloaded.isAutoFullscreenLandscape(), "AutoFullscreen not persisted");
        assertTrue(!reloaded.isKeepScreenOn(), "KeepScreenOn not persisted");
        assertTrue(!reloaded.isSafeAutoReconnect(), "SafeAutoReconnect not persisted");
        assertTrue(!reloaded.isPreviewsEnabled(), "PreviewsEnabled not persisted");
        assertTrue(reloaded.isAppLockEnabled(), "AppLockEnabled not persisted");
        pass("testAppPreferencesPersistenceAndDefaults");
    }

    private static void testCameraOrganizerSearchFavoritesLocationsPrivacy() {
        CameraProfile c1 = new CameraProfile();
        c1.name = "Patio Trasero";
        c1.location = "Exterior";
        c1.favorite = false;
        c1.protocol = CameraProfile.PROTO_ONVIF;
        c1.password = "UltraSecretPass999";

        CameraProfile c2 = new CameraProfile();
        c2.name = "Entrada Principal";
        c2.location = "Casa";
        c2.favorite = true;
        c2.protocol = CameraProfile.PROTO_V380;

        CameraProfile c3 = new CameraProfile();
        c3.name = "Caja Registradora";
        c3.location = "Comercio";
        c3.favorite = false;
        c3.protocol = CameraProfile.PROTO_RTSP;

        List<CameraProfile> all = Arrays.asList(c1, c2, c3);

        // Favorites-first ordering
        List<CameraProfile> favFirst = CameraOrganizer.filterAndSort(all, "", CameraOrganizer.FILTER_ALL, AppPreferences.SortOrder.FAVORITES_FIRST);
        assertTrue(favFirst.get(0) == c2, "Favorite camera must appear first");
        assertTrue(favFirst.get(1) == c3 && favFirst.get(2) == c1, "Non-favorites must sort alphabetically");

        // Favorites filter
        List<CameraProfile> onlyFavs = CameraOrganizer.filterAndSort(all, "", CameraOrganizer.FILTER_FAVORITES, AppPreferences.SortOrder.NAME_ASC);
        assertTrue(onlyFavs.size() == 1 && onlyFavs.get(0) == c2, "Favorites filter failed");

        // Location filter & grouping
        List<CameraProfile> extOnly = CameraOrganizer.filterAndSort(all, "", "Exterior", AppPreferences.SortOrder.NAME_ASC);
        assertTrue(extOnly.size() == 1 && extOnly.get(0) == c1, "Location filter failed");
        assertTrue(CameraOrganizer.extractDistinctLocations(all).size() == 3, "Expected 3 distinct locations");
        Map<String, List<CameraProfile>> grouped = CameraOrganizer.groupByLocation(all, "Otro");
        assertTrue(grouped.size() == 3, "Expected 3 location groups");

        // PRIVACY GUARANTEE: searching by password MUST return ZERO results!
        List<CameraProfile> secretSearch = CameraOrganizer.filterAndSort(all, "UltraSecretPass999", CameraOrganizer.FILTER_ALL, AppPreferences.SortOrder.NAME_ASC);
        assertTrue(secretSearch.isEmpty(), "CameraOrganizer MUST NEVER match against password fields!");
        pass("testCameraOrganizerSearchFavoritesLocationsPrivacy");
    }

    private static void testCameraProfileV120MigrationAndLosslessBackwardCompat() throws Exception {
        KeyGenerator kg = KeyGenerator.getInstance("AES");
        kg.init(256);
        SecretKey key = kg.generateKey();
        SecureCredentialCipher cipher = new SecureCredentialCipher(() -> key, true);
        CameraStore.InMemoryBackend backend = new CameraStore.InMemoryBackend();

        // Simulate v1.0.0 legacy profile lacking favorite/location/lastKnownStatus
        String legacyV100 = "[{\"id\":\"legacy-1\",\"name\":\"V380 Vieja\",\"protocol\":\"V380\",\"ip\":\"192.168.1.90\",\"port\":8800,\"deviceId\":\"77889900\",\"username\":\"admin\",\"password\":\"ClaveVieja!\"}]";
        backend.putStringSync(CameraStore.KEY_CAMERAS, legacyV100);

        CameraStore store = new CameraStore(backend, cipher);
        List<CameraProfile> migrated = store.loadAll();
        assertTrue(migrated.size() == 1, "Legacy v1.0.0 profile lost during v1.2.0 migration");
        CameraProfile p = migrated.get(0);
        assertTrue("ClaveVieja!".equals(p.password), "Password not preserved");
        assertTrue(!p.favorite && "".equals(p.location) && CameraProfile.STATUS_UNVERIFIED.equals(p.lastKnownStatus),
                "Default v1.2.0 metadata mismatch on migrated profile");

        // Enrich with v1.2.0 UX metadata and re-save
        p.favorite = true;
        p.location = "Casa";
        p.lastKnownResolution = "1920x1080";
        p.lastKnownStatus = CameraProfile.STATUS_CONNECTED;
        p.lastConnectedAt = 1798765432000L;
        store.upsert(p);

        List<CameraProfile> reloaded = store.loadAll();
        CameraProfile r = reloaded.get(0);
        assertTrue(r.favorite && "Casa".equals(r.location) && "1920x1080".equals(r.lastKnownResolution)
                && CameraProfile.STATUS_CONNECTED.equals(r.lastKnownStatus) && r.lastConnectedAt == 1798765432000L,
                "v1.2.0 UX metadata failed round-trip");
        assertTrue(!backend.getString(CameraStore.KEY_CAMERAS, "").contains("ClaveVieja!"),
                "Plaintext password leaked into CameraStore!");
        pass("testCameraProfileV120MigrationAndLosslessBackwardCompat");
    }

    private static void testPreviewCacheBoundsQuotaAndPrivacyCleanup() throws Exception {
        File tmpDir = Files.createTempDirectory("camlibre_preview_test_").toFile();
        try {
            PreviewCacheManager cache = new PreviewCacheManager(tmpDir);
            byte[] validThumb = new byte[1024];
            Arrays.fill(validThumb, (byte) 0x55);

            // Path traversal ID must be sanitized cleanly
            assertTrue(!PreviewCacheManager.sanitizeCameraId("../../etc/passwd").contains("/"), "Path traversal must be stripped");

            assertTrue(cache.savePreviewBytes("cam-a", validThumb), "Valid preview should save");
            assertTrue(cache.hasPreview("cam-a"), "Saved preview must be reported present");
            assertTrue(cache.getTotalCacheBytes() == 1024L, "Total cache bytes mismatch");

            // Oversized >256 KB single preview MUST be rejected
            byte[] oversized = new byte[PreviewCacheManager.MAX_SINGLE_PREVIEW_BYTES + 64];
            assertTrue(!cache.savePreviewBytes("cam-big", oversized), "Oversized preview must be rejected");
            assertTrue(!cache.hasPreview("cam-big"), "Oversized preview must not exist on disk");

            // Delete single preview
            cache.savePreviewBytes("cam-b", validThumb);
            cache.deletePreview("cam-a");
            assertTrue(!cache.hasPreview("cam-a") && cache.hasPreview("cam-b"), "Single preview delete failed");

            // Privacy clearAllCache
            long freed = cache.clearAllCache();
            assertTrue(freed == 1024L && cache.getTotalCacheBytes() == 0L, "clearAllCache must wipe previews and report freed bytes");
        } finally {
            File[] rem = tmpDir.listFiles();
            if (rem != null) for (File f : rem) f.delete();
            tmpDir.delete();
        }
        pass("testPreviewCacheBoundsQuotaAndPrivacyCleanup");
    }

    private static void testRecordingsRepositoryFilterSortMetadataAndSafeDeletionGuard() {
        // Filename builder & camera source parser
        String fn = RecordingsRepository.buildSafeCaptureFilename("Patio Principal #1", "20270101_143022", "mp4");
        assertTrue(fn.startsWith("CamLibre_Patio_Principal_1_20270101_143022.mp4"), "Unexpected safe filename: " + fn);
        assertTrue("Patio Principal 1".equals(RecordingsRepository.parseCameraSourceFromFilename(fn)), "Camera source parse failed");
        assertTrue("".equals(RecordingsRepository.parseCameraSourceFromFilename("CamLibre_20270101_143022.mp4")), "Legacy filename should return empty camera source");

        // Filter & sort
        MediaItem vidOld = new MediaItem("1", fn, true, 1000L, 4_500_000L, 35_000L, "content://v/1", "/storage/Movies/CamLibre/" + fn, "Patio Principal 1", "video/mp4");
        MediaItem imgNew = new MediaItem("2", "CamLibre_Entrada_20270101_150000.jpg", false, 5000L, 180_000L, 0L, "content://i/2", "/storage/Pictures/CamLibre/CamLibre_Entrada_20270101_150000.jpg", "Entrada", "image/jpeg");
        List<MediaItem> all = Arrays.asList(vidOld, imgNew);

        List<MediaItem> newest = RecordingsRepository.filterAndSort(all, MediaFilter.ALL, MediaSort.NEWEST_FIRST);
        assertTrue(newest.get(0) == imgNew && newest.get(1) == vidOld, "Newest sort failed");
        assertTrue(RecordingsRepository.filterAndSort(all, MediaFilter.VIDEOS, MediaSort.NEWEST_FIRST).size() == 1, "Video filter failed");
        assertTrue(RecordingsRepository.filterAndSort(all, MediaFilter.PHOTOS, MediaSort.NEWEST_FIRST).size() == 1, "Photo filter failed");
        assertTrue("00:35".equals(RecordingsRepository.formatDuration(35_000L)), "Duration format failed");
        assertTrue(RecordingsRepository.formatBytes(1024L * 1024L).startsWith("1.0 MB"), "Bytes format failed");

        // SAFE DELETION GUARD: MUST reject non-CamLibre files!
        assertTrue(RecordingsRepository.isOwnedByCamLibre(vidOld), "Owned MP4 must pass guard");
        assertTrue(RecordingsRepository.isOwnedByCamLibre(imgNew), "Owned JPEG must pass guard");
        MediaItem foreignDcim = new MediaItem("3", "IMG_20270101.jpg", false, 100L, 1000L, 0L, "content://i/3", "/storage/DCIM/Camera/IMG_20270101.jpg", "", "image/jpeg");
        MediaItem foreignOutsideDir = new MediaItem("4", "CamLibre_fake.mp4", true, 100L, 1000L, 0L, "content://v/4", "/storage/Download/CamLibre_fake.mp4", "", "video/mp4");
        MediaItem foreignExt = new MediaItem("5", "CamLibre_script.sh", false, 100L, 1000L, 0L, "", "/storage/Movies/CamLibre/CamLibre_script.sh", "", "text/plain");
        assertTrue(!RecordingsRepository.isOwnedByCamLibre(foreignDcim), "Foreign DCIM photo MUST be rejected by safe deletion guard");
        assertTrue(!RecordingsRepository.isOwnedByCamLibre(foreignOutsideDir), "File outside CamLibre folder MUST be rejected");
        assertTrue(!RecordingsRepository.isOwnedByCamLibre(foreignExt), "Non-media file extension MUST be rejected");
        pass("testRecordingsRepositoryFilterSortMetadataAndSafeDeletionGuard");
    }

    private static void testCapabilitiesGateControlsAccurately() {
        CameraCapabilities mjpegCaps = CameraCapabilities.builder().video(true).snapshots(true).build();
        assertTrue(mjpegCaps.video && mjpegCaps.snapshots && !mjpegCaps.ptz && !mjpegCaps.recording && !mjpegCaps.audio && !mjpegCaps.twoWayAudio,
                "MJPEG must not claim unsupported PTZ/recording/audio/2-way mic");

        CameraCapabilities onvifPtzCaps = CameraCapabilities.builder()
                .video(true).audio(true).ptz(true).zoom(true).presets(true).recording(true).snapshots(true).build();
        assertTrue(onvifPtzCaps.ptz && onvifPtzCaps.zoom && onvifPtzCaps.presets && !onvifPtzCaps.twoWayAudio,
                "ONVIF must reflect verified PTZ/Zoom/Presets without fake 2-way audio");
        pass("testCapabilitiesGateControlsAccurately");
    }

    private static void testErrorTaxonomyGuidanceAndNoAuthAutoRetry() {
        CameraError auth = CameraError.of(CameraError.Code.AUTH_FAILED, "401 password=MySecret123");
        CameraError cert = CameraError.of(CameraError.Code.CERTIFICATE_ERROR, "PKIX path failed");
        CameraError fw = CameraError.of(CameraError.Code.FIRMWARE_UNSUPPORTED, "0x9c");
        CameraError offline = CameraError.of(CameraError.Code.OFFLINE, "EHOSTUNREACH");

        assertTrue(auth.isAuthFailure() && !auth.recoverable, "AUTH_FAILED must NEVER be auto-recoverable");
        assertTrue(!auth.technicalDetail.contains("MySecret123"), "Error technicalDetail must sanitize password=");
        assertTrue(!cert.recoverable && !fw.recoverable, "Cert & unsupported firmware must not auto-retry");
        assertTrue(offline.recoverable, "OFFLINE should remain recoverable");
        pass("testErrorTaxonomyGuidanceAndNoAuthAutoRetry");
    }

    private static void testPtzSafetyTimeoutAndNoDuplicateSession() {
        assertTrue(PtzControlView.SAFETY_STOP_TIMEOUT_MS > 0 && PtzControlView.SAFETY_STOP_TIMEOUT_MS <= 15_000L,
                "PTZ safety stop timeout must be bounded <= 15s");
        CameraConnectionManager cm = CameraEngine.getInstance().getConnectionManager();
        assertTrue(cm.getActiveSessionCount() == 0, "No lingering active sessions should remain");
        pass("testPtzSafetyTimeoutAndNoDuplicateSession");
    }

    private static void testManifestSecurityAndAdaptiveIconResources() throws Exception {
        String manifest = Files.readString(new File("app/src/main/AndroidManifest.xml").toPath());
        assertTrue(manifest.contains("android:allowBackup=\"false\""), "allowBackup must remain false");
        assertTrue(manifest.contains("android:icon=\"@mipmap/ic_launcher\""), "Must use adaptive mipmap launcher icon");
        assertTrue(manifest.contains("android:name=\".ui.OnboardingActivity\"") && manifest.contains("android:exported=\"false\""),
                "OnboardingActivity must be registered and non-exported");

        String adaptive = Files.readString(new File("app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml").toPath());
        assertTrue(adaptive.contains("<adaptive-icon") && adaptive.contains("<monochrome"),
                "Adaptive icon must include monochrome layer for Android 13+");
        pass("testManifestSecurityAndAdaptiveIconResources");
    }

    private static void testMission02PerformanceAndMemoryBaseline() throws Exception {
        int threadsBefore = Thread.activeCount();

        // Benchmark organizing 100 cameras x 200 filter+sort queries
        List<CameraProfile> hundred = new ArrayList<>();
        String[] locs = { "Casa", "Comercio", "Oficina", "Depósito", "Exterior" };
        for (int i = 0; i < 100; i++) {
            CameraProfile p = new CameraProfile();
            p.name = "Camara " + i;
            p.location = locs[i % locs.length];
            p.favorite = (i % 7 == 0);
            hundred.add(p);
        }
        long t0 = System.nanoTime();
        for (int q = 0; q < 200; q++) {
            List<CameraProfile> res = CameraOrganizer.filterAndSort(hundred, "Camara", CameraOrganizer.FILTER_ALL, AppPreferences.SortOrder.FAVORITES_FIRST);
            assertTrue(res.size() == 100, "Benchmark result mismatch");
        }
        double orgMs = (System.nanoTime() - t0) / 1_000_000.0;

        // Benchmark 50 bounded preview cache write+delete cycles
        File tmpDir = Files.createTempDirectory("camlibre_perf_cache_").toFile();
        double cacheMs;
        try {
            PreviewCacheManager cache = new PreviewCacheManager(tmpDir);
            byte[] sample = new byte[12 * 1024];
            long c0 = System.nanoTime();
            for (int i = 0; i < 50; i++) {
                cache.savePreviewBytes("perf-" + i, sample);
            }
            cache.clearAllCache();
            cacheMs = (System.nanoTime() - c0) / 1_000_000.0;
        } finally {
            tmpDir.delete();
        }

        int threadsAfter = Thread.activeCount();
        long heapKb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1024;
        System.out.printf("   [PERF M02] 200x sort/filter(100 cams): %.2f ms | 50x preview cache cycles: %.2f ms | Heap: %d KB | Thread delta: %d%n",
                orgMs, cacheMs, heapKb, threadsAfter - threadsBefore);
        assertTrue(threadsAfter - threadsBefore == 0, "Zero thread leaks expected");
        pass("testMission02PerformanceAndMemoryBaseline");
    }
}
