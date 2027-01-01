import com.camlibre.app.ai.MotionDetector;
import com.camlibre.app.diagnostics.SessionDiagnostics;
import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.nvr.RecordingState;
import com.camlibre.app.remote.EncryptedConfigBackupManager;
import com.camlibre.app.remote.RemoteAccessManager;
import com.camlibre.app.resources.ResourceBudgetManager;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;

/**
 * Mission 07 — v2.0.0 RC Release Certification, Documentation & Policy Audit Suite (6 suites).
 */
public class Mission07ReleaseCertTests {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean cond, String detail) {
        if (cond) {
            passed++;
            System.out.println("[PASS] " + name);
        } else {
            failed++;
            System.err.println("[FAIL] " + name + " :: " + detail);
        }
    }

    public static void main(String[] args) throws Exception {
        test01VersionMetadataConsistency();
        test02ZeroExternalDependenciesVerified();
        test03MandatoryV2DocumentationPresent();
        test04ManifestAndSecurityHardeningAudit();
        test05CrossMissionCoreSmokeCheck();
        test06HonestCertificationGuard();

        System.out.println("====================================================");
        System.out.println("Mission 07 Release Certification QA: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void test01VersionMetadataConsistency() throws Exception {
        String buildSh = readText("build.sh");
        boolean ok = "2.0.0".equals(SessionDiagnostics.APP_VERSION)
                && buildSh.contains("CAMLIBRE_VERSION_CODE:-10")
                && buildSh.contains("CAMLIBRE_VERSION_NAME:-2.0.0");
        check("M07.1 Version metadata consistency (v2.0.0 / versionCode=10)", ok,
                "APP_VERSION=" + SessionDiagnostics.APP_VERSION);
    }

    private static void test02ZeroExternalDependenciesVerified() {
        File libsDir = new File("app/libs");
        File gradleFile = new File("app/build.gradle");
        File gradleKts = new File("app/build.gradle.kts");
        boolean noThirdPartyJars = !libsDir.exists() || (libsDir.listFiles() == null || libsDir.listFiles().length == 0);
        boolean noGradleDeps = !gradleFile.exists() && !gradleKts.exists();
        check("M07.2 Zero external third-party dependencies verified",
                noThirdPartyJars && noGradleDeps,
                "noJars=" + noThirdPartyJars + " noGradle=" + noGradleDeps);
    }

    private static void test03MandatoryV2DocumentationPresent() {
        String[] requiredDocs = new String[] {
                "README.md",
                "CHANGELOG.md",
                "SECURITY.md",
                "PRIVACY-POLICY.md",
                "LICENSES-AND-DEPENDENCIES.md",
                "docs/USER-MANUAL.md",
                "docs/TROUBLESHOOTING.md",
                "docs/COMPATIBILITY-MATRIX.md",
                "docs/ROADMAP.md",
                "docs/audit/MASTER-MISSION-FINAL-AUDIT.md",
                "docs/audit/PRODUCTION-READINESS-REPORT.md",
                "docs/testing/ANDROID-VALIDATION-MATRIX.md",
                "docs/security/FINAL-SECURITY-REPORT.md",
                "docs/performance/FINAL-PERFORMANCE-REPORT.md"
        };
        StringBuilder missing = new StringBuilder();
        for (String path : requiredDocs) {
            File f = new File(path);
            if (!f.exists() || f.length() < 100) {
                if (missing.length() > 0) missing.append(", ");
                missing.append(path);
            }
        }
        check("M07.3 All 14 mandatory v2.0 documentation & audit reports present",
                missing.length() == 0, "Missing/empty: " + missing);
    }

    private static void test04ManifestAndSecurityHardeningAudit() throws Exception {
        String manifest = readText("app/src/main/AndroidManifest.xml");
        boolean ok = manifest.contains("package=\"com.camlibre.app\"")
                && manifest.contains("android:allowBackup=\"false\"")
                && manifest.contains("android:networkSecurityConfig=\"@xml/network_security_config\"")
                && !manifest.contains("MANAGE_EXTERNAL_STORAGE")
                && !manifest.contains("RECORD_AUDIO")
                && !manifest.contains("ACCESS_FINE_LOCATION")
                && !manifest.contains("android.permission.CAMERA");

        // Only MainActivity should be exported="true"
        int exportedTrueCount = countOccurrences(manifest, "android:exported=\"true\"");
        check("M07.4 Manifest security audit (allowBackup=false, minimal permissions, single exported entry)",
                ok && exportedTrueCount == 1,
                "ok=" + ok + " exportedTrueCount=" + exportedTrueCount);
    }

    private static void test05CrossMissionCoreSmokeCheck() throws Exception {
        CameraCapabilities caps = new CameraCapabilities.Builder().video(true).audio(false).ptz(true).build();
        MotionDetector md = new MotionDetector();
        CameraProfile p = new CameraProfile();
        p.id = "smoke-cam";
        p.name = "Smoke";
        p.password = "SmokeSecret!2027";
        String env = EncryptedConfigBackupManager.exportEncryptedConfig(
                Collections.singletonList(p), "SmokeBackupPass!9".toCharArray(), true);

        boolean ok = caps.video && !caps.audio && caps.ptz
                && !md.supportsBiometricIdentification()
                && !RecordingState.COMPLETED.canTransitionTo(RecordingState.RECORDING)
                && ResourceBudgetManager.OperatingProfile.AUTO != null
                && RemoteAccessManager.classifyEndpoint("rtsp://192.168.0.10:554/h264", false, false)
                        == RemoteAccessManager.ConnectionLocality.LAN_DIRECT
                && !env.contains("SmokeSecret!2027");
        check("M07.5 Cross-mission core integration smoke check (M00–M06)", ok, "smoke failed");
    }

    private static void test06HonestCertificationGuard() throws Exception {
        String readiness = readText("docs/audit/PRODUCTION-READINESS-REPORT.md");
        String matrix = readText("docs/testing/ANDROID-VALIDATION-MATRIX.md");
        boolean honest = readiness.contains("ANDROID_RUNTIME_BLOCKED")
                && readiness.contains("HARDWARE_REQUIRED")
                && !readiness.contains("CERTIFIED_PRODUCTION_READY")
                && matrix.contains("ANDROID_RUNTIME_BLOCKED");
        check("M07.6 Honest certification guard (declares ANDROID_RUNTIME_BLOCKED & HARDWARE_REQUIRED)",
                honest, "Readiness/matrix missing honest runtime status markers");
    }

    private static String readText(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int idx = 0;
        while ((idx = haystack.indexOf(needle, idx)) != -1) {
            count++;
            idx += needle.length();
        }
        return count;
    }
}
