import com.camlibre.app.ai.EventRecordingCoordinator;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.nvr.LocalNvrEngine;
import com.camlibre.app.nvr.RecordingIndexRepository;
import com.camlibre.app.nvr.RecordingPolicyEngine;
import com.camlibre.app.nvr.RecordingState;
import com.camlibre.app.nvr.ai.Mission05Contracts;
import com.camlibre.app.remote.RemoteAccessManager;
import com.camlibre.app.storage.AppPreferences;
import java.nio.file.Files;
import java.io.File;

public final class FinalIntegrationTests {
    private static void require(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
    public static void main(String[] args) throws Exception {
        require(!RemoteAccessManager.isAuthorizedEndpoint("rtsp://100.80.1.2:554/live", false, true),
                "CGNAT overlay alone must not authorize");
        require(!RemoteAccessManager.isAuthorizedEndpoint("rtsp://100.80.1.2:554/live", true, false),
                "VPN without opt-in must not authorize");
        require(RemoteAccessManager.isAuthorizedEndpoint("rtsp://100.80.1.2:554/live", true, true),
                "Authorized VPN endpoint");
        require(!RemoteAccessManager.isAuthorizedEndpoint("rtsp://example.org/live", true, true),
                "Unencrypted public endpoint blocked");
        require(RemoteAccessManager.isAuthorizedEndpoint("rtsps://example.org/live", false, true)
                && !RemoteAccessManager.isAuthorizedEndpoint("rtsps://example.org/live", false, false),
                "Explicit public TLS opt-in");
        System.out.println("PASS: production remote gate");
        AppPreferences prefs = new AppPreferences(new AppPreferences.InMemoryBackend());
        require(!prefs.isRemoteAccessEnabled() && !prefs.isLiveMotionEnabled(), "Private defaults");
        prefs.setRemoteAccessEnabled(true); prefs.setLiveMotionEnabled(true);
        require(prefs.isRemoteAccessEnabled() && prefs.isLiveMotionEnabled(), "Explicit opt-in persists");
        System.out.println("PASS: opt-in settings");
        File root = Files.createTempDirectory("camlibre_final_").toFile();
        LocalNvrEngine nvr = new LocalNvrEngine(RecordingIndexRepository.createInMemory(),
                new File(root, "seg"), new File(root, "tmp"), new File(root, "export"));
        try {
            CameraProfile cam = new CameraProfile(); cam.id = "owned-test"; cam.protocol = CameraProfile.PROTO_RTSP;
            RecordingPolicyEngine.EnvironmentSignals env = new RecordingPolicyEngine.EnvironmentSignals(
                    true, 100, 0, false, true, true, false);
            nvr.startRecordingSession(cam, true, false, env, null, "", 1000L);
            require(nvr.isRecording(cam.id), "manual session");
            EventRecordingCoordinator events = new EventRecordingCoordinator(nvr, 65536);
            Mission05Contracts.DetectionEvent event = new Mission05Contracts.DetectionEvent(
                    "e", cam.id, "", Mission05Contracts.EventKind.FUTURE_MOTION_EVENT, 2000L, 1f, "motion");
            events.onRealMotionEvent(cam, event, new Mission05Contracts.EventRecordingPolicy(true, 0, 5), env, null);
            events.tickPostEventExpirations(10000L);
            require(nvr.isRecording(cam.id), "motion event must not stop existing manual recording");
            System.out.println("PASS: event ownership isolation");
        } finally {
            nvr.shutdown();
            try (java.util.stream.Stream<java.nio.file.Path> paths = Files.walk(root.toPath())) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            }
        }
        System.out.println("Final integration regressions: 3 passed, 0 failed");
    }
}
