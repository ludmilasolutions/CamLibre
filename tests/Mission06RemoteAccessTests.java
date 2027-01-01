import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.remote.EncryptedConfigBackupManager;
import com.camlibre.app.remote.RemoteAccessManager;
import com.camlibre.app.remote.RemoteAccessManager.ConnectionLocality;
import com.camlibre.app.remote.RemoteAccessManager.ConnectivityProbeResult;
import com.camlibre.app.remote.RemoteAccessManager.RemoteEndpointConfig;
import com.camlibre.app.remote.RemoteAccessManager.RemoteQualityProfile;

import lab.DeviceLabSimulators;

import java.io.File;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Mission 06 — Secure Remote Access & Encrypted Local Config Backup QA Suite (8 suites).
 */
public class Mission06RemoteAccessTests {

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
        test01EndpointLocalityClassification();
        test02DataSaverAndMeteredStreamPolicy();
        test03RealTcpConnectivityProbe();
        test04StrictTlsCertificateRejection();
        test05EncryptedConfigBackupRoundTrip();
        test06BackupWrongPasswordAndTamperRejection();
        test07BackupDeduplicationAndConflictPlan();
        test08SecurityPolicyComplianceAudit();

        System.out.println("====================================================");
        System.out.println("Mission 06 Remote Access QA: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void test01EndpointLocalityClassification() {
        ConnectionLocality lan = RemoteAccessManager.classifyEndpoint("rtsp://192.168.1.40:554/stream1", false, false);
        ConnectionLocality lanViaVpn = RemoteAccessManager.classifyEndpoint("rtsp://192.168.1.40:554/stream1", true, false);
        ConnectionLocality overlayCgnat = RemoteAccessManager.classifyEndpoint("rtsp://100.88.10.5:554/stream1", false, false);
        ConnectionLocality overlayUla = RemoteAccessManager.classifyEndpoint("rtsp://[fd7a:115c:a1e0::1]:554/stream1", false, false);
        ConnectionLocality blockedWan = RemoteAccessManager.classifyEndpoint("rtsps://cam.example.org:322/live", false, false);
        ConnectionLocality tlsWan = RemoteAccessManager.classifyEndpoint("rtsps://cam.example.org:322/live", false, true);
        ConnectionLocality unencWan = RemoteAccessManager.classifyEndpoint("rtsp://cam.example.org:554/live", false, true);

        boolean ok = lan == ConnectionLocality.LAN_DIRECT
                && lanViaVpn == ConnectionLocality.VPN_PRIVATE
                && overlayCgnat == ConnectionLocality.VPN_PRIVATE
                && overlayUla == ConnectionLocality.VPN_PRIVATE
                && blockedWan == ConnectionLocality.BLOCKED_DISABLED
                && tlsWan == ConnectionLocality.REMOTE_TLS_AUTHORIZED
                && unencWan == ConnectionLocality.REMOTE_UNENCRYPTED_WARNING;
        check("M06.1 Endpoint locality priority (LAN -> VPN -> TLS -> Unencrypted warning / Opt-in disabled)",
                ok, "lan=" + lan + " vpn=" + lanViaVpn + " cgnat=" + overlayCgnat
                        + " ula=" + overlayUla + " blocked=" + blockedWan
                        + " tls=" + tlsWan + " unenc=" + unencWan);
    }

    private static void test02DataSaverAndMeteredStreamPolicy() {
        boolean lanAlwaysHd = RemoteAccessManager.shouldRequestMainStream(
                ConnectionLocality.LAN_DIRECT, RemoteQualityProfile.SD_DATA_SAVER, false);
        boolean vpnDataSaverSd = !RemoteAccessManager.shouldRequestMainStream(
                ConnectionLocality.VPN_PRIVATE, RemoteQualityProfile.SD_DATA_SAVER, false);
        boolean cellularBalancedSd = !RemoteAccessManager.shouldRequestMainStream(
                ConnectionLocality.REMOTE_TLS_AUTHORIZED, RemoteQualityProfile.BALANCED, true);
        boolean cellularHdForcedSd = !RemoteAccessManager.shouldRequestMainStream(
                ConnectionLocality.REMOTE_TLS_AUTHORIZED, RemoteQualityProfile.HD_WIFI_ONLY, true);
        boolean wifiHdAllowed = RemoteAccessManager.shouldRequestMainStream(
                ConnectionLocality.REMOTE_TLS_AUTHORIZED, RemoteQualityProfile.HD_WIFI_ONLY, false);

        check("M06.2 Cellular data-saver & adaptive remote stream quality policy",
                lanAlwaysHd && vpnDataSaverSd && cellularBalancedSd && cellularHdForcedSd && wifiHdAllowed,
                "lanHd=" + lanAlwaysHd + " vpnSd=" + vpnDataSaverSd + " cellBal=" + cellularBalancedSd
                        + " cellHd=" + cellularHdForcedSd + " wifiHd=" + wifiHdAllowed);
    }

    private static void test03RealTcpConnectivityProbe() throws Exception {
        try (ServerSocket ss = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))) {
            int port = ss.getLocalPort();
            Thread accept = new Thread(() -> {
                try (Socket s = ss.accept()) {
                    s.setSoTimeout(500);
                } catch (Exception ignored) {}
            }, "M06ProbeTest");
            accept.setDaemon(true);
            accept.start();

            ConnectivityProbeResult okRes = RemoteAccessManager.probeEndpoint(
                    "rtsp://127.0.0.1:" + port + "/live", false, false, 2000);
            ConnectivityProbeResult blockedRes = RemoteAccessManager.probeEndpoint(
                    "rtsps://203.0.113.10:322/live", false, false, 500);
            ConnectivityProbeResult unreachableRes = RemoteAccessManager.probeEndpoint(
                    "rtsp://127.0.0.1:1/live", false, false, 500);

            check("M06.3 Real TCP endpoint probe (reachable + blocked opt-in + unreachable)",
                    okRes.reachable && okRes.locality == ConnectionLocality.LAN_DIRECT
                            && !blockedRes.reachable && blockedRes.locality == ConnectionLocality.BLOCKED_DISABLED
                            && !unreachableRes.reachable,
                    "ok=" + okRes.reachable + " blocked=" + blockedRes.locality + " unreach=" + unreachableRes.reachable);
        }
    }

    private static void test04StrictTlsCertificateRejection() throws Exception {
        try (DeviceLabSimulators.MockUntrustedTlsServer tlsServer = new DeviceLabSimulators.MockUntrustedTlsServer()) {
            int port = tlsServer.getPort();
            ConnectivityProbeResult res = RemoteAccessManager.probeEndpoint(
                    "rtsps://127.0.0.1:" + port + "/live", false, true, 3000);
            check("M06.4 Strict TLS validation rejects untrusted/self-signed certificate",
                    !res.reachable && !res.tlsVerified && res.certificateRejected,
                    "reachable=" + res.reachable + " tlsVerified=" + res.tlsVerified
                            + " certRejected=" + res.certificateRejected + " msg=" + res.message);
        }
    }

    private static void test05EncryptedConfigBackupRoundTrip() throws Exception {
        CameraProfile p1 = new CameraProfile();
        p1.id = "cam-entry-01";
        p1.name = "Entrada Principal";
        p1.protocol = CameraProfile.PROTO_RTSP;
        p1.ip = "192.168.1.50";
        p1.port = 554;
        p1.streamUrl = "rtsp://192.168.1.50:554/stream1";
        p1.username = "camadmin";
        p1.password = "SuperSecretPass!2027";
        p1.location = "Casa";
        p1.favorite = true;

        char[] pass = "CamLibreBackup#2027".toCharArray();
        String envelope = EncryptedConfigBackupManager.exportEncryptedConfig(
                Collections.singletonList(p1), pass, true);

        boolean noPlaintextLeak = !envelope.contains("SuperSecretPass!2027")
                && !envelope.contains("camadmin")
                && !envelope.contains("192.168.1.50")
                && envelope.contains("AES-256-GCM")
                && envelope.contains("PBKDF2WithHmacSHA256");

        EncryptedConfigBackupManager.ImportPlan plan = EncryptedConfigBackupManager.decryptAndPlanImport(
                envelope, pass, Collections.emptySet());
        boolean roundTripOk = plan.formatVersion == EncryptedConfigBackupManager.FORMAT_VERSION
                && plan.newProfiles.size() == 1
                && plan.conflictingProfiles.isEmpty()
                && "cam-entry-01".equals(plan.newProfiles.get(0).id)
                && "SuperSecretPass!2027".equals(plan.newProfiles.get(0).password)
                && "Casa".equals(plan.newProfiles.get(0).location);

        check("M06.5 PBKDF2 + AES-256-GCM config backup round-trip with zero plaintext leak",
                noPlaintextLeak && roundTripOk,
                "noPlaintextLeak=" + noPlaintextLeak + " roundTripOk=" + roundTripOk);
    }

    private static void test06BackupWrongPasswordAndTamperRejection() throws Exception {
        CameraProfile p = new CameraProfile();
        p.id = "cam-tamper-01";
        p.name = "Patio";
        p.password = "MyCamPass99";

        String envelope = EncryptedConfigBackupManager.exportEncryptedConfig(
                Collections.singletonList(p), "CorrectPassphrase#1".toCharArray(), true);

        boolean wrongPassRejected = false;
        try {
            EncryptedConfigBackupManager.decryptAndPlanImport(
                    envelope, "WrongPassphrase#999".toCharArray(), Collections.emptySet());
        } catch (Exception expected) {
            wrongPassRejected = true;
        }

        // Flip a character inside the Base64 ciphertext payload
        int ctIdx = envelope.indexOf("\"ciphertext\":\"") + 14;
        char orig = envelope.charAt(ctIdx + 4);
        char flipped = (orig == 'A') ? 'B' : 'A';
        String tampered = envelope.substring(0, ctIdx + 4) + flipped + envelope.substring(ctIdx + 5);

        boolean tamperRejected = false;
        try {
            EncryptedConfigBackupManager.decryptAndPlanImport(
                    tampered, "CorrectPassphrase#1".toCharArray(), Collections.emptySet());
        } catch (Exception expected) {
            tamperRejected = true;
        }

        boolean shortPassRejected = false;
        try {
            EncryptedConfigBackupManager.exportEncryptedConfig(
                    Collections.singletonList(p), "12345".toCharArray(), false);
        } catch (IllegalArgumentException expected) {
            shortPassRejected = true;
        }

        check("M06.6 Backup rejects wrong password, tampered GCM ciphertext, and weak (<8) passphrase",
                wrongPassRejected && tamperRejected && shortPassRejected,
                "wrongPass=" + wrongPassRejected + " tamper=" + tamperRejected + " shortPass=" + shortPassRejected);
    }

    private static void test07BackupDeduplicationAndConflictPlan() throws Exception {
        CameraProfile p1 = new CameraProfile();
        p1.id = "cam-existing";
        p1.name = "Existente";

        CameraProfile p1Dup = new CameraProfile();
        p1Dup.id = "cam-existing";
        p1Dup.name = "Duplicada en archivo";

        CameraProfile p2 = new CameraProfile();
        p2.id = "cam-brand-new";
        p2.name = "Nueva";

        char[] pass = "StrongBackupPass!9".toCharArray();
        String env = EncryptedConfigBackupManager.exportEncryptedConfig(
                Arrays.asList(p1, p1Dup, p2), pass, false);

        Set<String> existing = new HashSet<>(Collections.singletonList("cam-existing"));
        EncryptedConfigBackupManager.ImportPlan plan = EncryptedConfigBackupManager.decryptAndPlanImport(
                env, pass, existing);

        boolean ok = plan.newProfiles.size() == 1
                && "cam-brand-new".equals(plan.newProfiles.get(0).id)
                && plan.conflictingProfiles.size() == 1
                && "cam-existing".equals(plan.conflictingProfiles.get(0).id)
                && plan.duplicateSkippedInFile == 1;
        check("M06.7 Import plan deduplicates in-file IDs and isolates conflicts before overwrite",
                ok, "new=" + plan.newProfiles.size() + " conflicts=" + plan.conflictingProfiles.size()
                        + " dupSkipped=" + plan.duplicateSkippedInFile);
    }

    private static void test08SecurityPolicyComplianceAudit() throws Exception {
        RemoteEndpointConfig defaultCfg = new RemoteEndpointConfig("cam-default");
        boolean disabledByDefault = !defaultCfg.remoteAccessEnabled && !defaultCfg.allowMeteredCellular;

        File manifest = new File("app/src/main/AndroidManifest.xml");
        String manifestText = new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8);
        boolean noInvasivePerms = !manifestText.contains("MANAGE_EXTERNAL_STORAGE")
                && !manifestText.contains("RECORD_AUDIO")
                && !manifestText.contains("ACCESS_FINE_LOCATION");

        File remoteSrc = new File("app/src/main/java/com/camlibre/app/remote/RemoteAccessManager.java");
        String remoteText = new String(Files.readAllBytes(remoteSrc.toPath()), StandardCharsets.UTF_8);
        boolean noUpnpOrTrustAll = !remoteText.contains("AddPortMapping")
                && !remoteText.contains("X509TrustManager");

        check("M06.8 Zero UPnP/port-forwarding, zero invasive permissions, remote access disabled by default",
                disabledByDefault && noInvasivePerms && noUpnpOrTrustAll,
                "disabledByDefault=" + disabledByDefault + " noInvasivePerms=" + noInvasivePerms
                        + " noUpnpOrTrustAll=" + noUpnpOrTrustAll);
    }
}
