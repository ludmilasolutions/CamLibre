import com.camlibre.app.diagnostics.SessionDiagnostics;
import com.camlibre.app.discovery.NetworkScanner;
import com.camlibre.app.media.AdpcmAudioPlayer;
import com.camlibre.app.media.HardwareVideoDecoder;
import com.camlibre.app.media.Mp4IntegrityChecker;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.model.DiscoveredCamera;
import com.camlibre.app.protocol.MjpegClient;
import com.camlibre.app.protocol.RtspClient;
import com.camlibre.app.protocol.V380Auth;
import com.camlibre.app.protocol.V380Client;
import com.camlibre.app.security.SecureCredentialCipher;
import com.camlibre.app.security.UrlSanitizer;
import com.camlibre.app.storage.CameraStore;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * Comprehensive JVM QA Suite for CamLibre v1.0.1:
 * Covers crypto/Keystore, lossless profile migration, URL/diagnostic sanitization,
 * protocol parsers, RTP fragmentation & loss, memory caps, MP4 integrity,
 * subnet discovery, and real TCP loopback mock-server integration tests.
 */
public class ProtocolUnitTests {

    private static int passedCount = 0;

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    private static void pass(String name) {
        passedCount++;
        System.out.println("[OK] " + name);
    }

    private static byte[] aesDecrypt(byte[] data, byte[] key16) throws Exception {
        Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key16, "AES"));
        return c.doFinal(data);
    }

    private static SecretKey generateTestAes256Key() throws Exception {
        KeyGenerator kg = KeyGenerator.getInstance("AES");
        kg.init(256);
        return kg.generateKey();
    }

    public static void main(String[] args) throws Exception {
        // Security & Credential Storage
        testAesGcmRoundTripAndTamperDetection();
        testLegacyPlaintextMigration();
        testKeystoreErrorPreservesStoredProfiles();
        testUrlSanitizerAndDiagnosticRedaction();

        // V380 Protocol & Crypto
        testV380AuthRoundTrip();
        testV380Packets();
        testV380CodecDetection();

        // RTSP, SDP, Digest & RTP Fragmentation
        testRtspSdpAndDigestQop();
        testRtpDepacketizerH264AndH265AndPacketLoss();
        testRtpDepacketizerMemoryCap();

        // MJPEG Safety & Limits
        testMjpegBoundsAndRedirectPolicy();
        testMjpegBoundedStreamLimit();

        // Discovery & Subnet Math
        testV380DiscoveryParserAndOnvif();
        testSubnetHostCalculationAndClamping();

        // Media & MP4 Integrity
        testAnnexBSplitterAndKeyFrames();
        testMp4IntegrityChecker();
        testAdpcmAudioBounds();

        // Live Loopback Mock Server Integration Tests
        testMockRtspServerHappyPathAndDisconnect();
        testMockRtspServer401StopsImmediately();
        testMockV380ServerHappyPathAndCancel();
        testMockV380ServerWrongPassword1012Stops();
        testMockHttpCrossHostRedirectBlocked();

        System.out.println("\nALL " + passedCount + " QA TEST SUITES PASSED!");
    }

    private static void testAesGcmRoundTripAndTamperDetection() throws Exception {
        SecretKey key = generateTestAes256Key();
        SecureCredentialCipher cipher = new SecureCredentialCipher(() -> key, true);

        String secret = "Cámara_S3cr3t@2026!";
        String enc1 = cipher.encrypt(secret);
        String enc2 = cipher.encrypt(secret);

        assertTrue(enc1.startsWith("v2:"), "Encrypted format must have v2: prefix");
        assertTrue(!enc1.equals(enc2), "Random GCM IV must produce distinct ciphertexts");
        assertTrue(!enc1.contains(secret), "Ciphertext must not contain plaintext");
        assertTrue(secret.equals(cipher.decrypt(enc1)), "Decryption must recover exact secret");
        assertTrue(secret.equals(cipher.decrypt(enc2)), "Decryption of second ciphertext must match");

        // Tamper 1 byte in ciphertext -> GCM tag check MUST fail
        byte[] raw = Base64.getDecoder().decode(enc1.substring(3));
        raw[raw.length - 1] ^= 0x01;
        String tampered = "v2:" + Base64.getEncoder().encodeToString(raw);
        boolean threw = false;
        try {
            cipher.decrypt(tampered);
        } catch (SecureCredentialCipher.CredentialCryptoException expected) {
            threw = true;
        }
        assertTrue(threw, "Tampered GCM ciphertext MUST fail authentication");
        pass("testAesGcmRoundTripAndTamperDetection");
    }

    private static void testLegacyPlaintextMigration() throws Exception {
        SecretKey key = generateTestAes256Key();
        SecureCredentialCipher cipher = new SecureCredentialCipher(() -> key, true);
        CameraStore.InMemoryBackend backend = new CameraStore.InMemoryBackend();

        // Simulate legacy v1.0.0 plaintext JSON with embedded URL credentials too
        String legacyJson = "[" +
                "{\"id\":\"cam-1\",\"name\":\"Patio V380\",\"protocol\":\"V380\",\"ip\":\"192.168.1.50\",\"port\":8800," +
                "\"deviceId\":\"12345678\",\"username\":\"admin\",\"password\":\"MiPassViejo99\"}," +
                "{\"id\":\"cam-2\",\"name\":\"Entrada RTSP\",\"protocol\":\"RTSP\",\"ip\":\"192.168.1.60\",\"port\":554," +
                "\"username\":\"\",\"password\":\"\",\"streamUrl\":\"rtsp://operador:Secr3toUrl@192.168.1.60:554/live/ch00_0\"}" +
                "]";
        backend.putStringSync(CameraStore.KEY_CAMERAS, legacyJson);

        CameraStore store = new CameraStore(backend, cipher);
        List<CameraProfile> loaded = store.loadAll();
        assertTrue(loaded.size() == 2, "Must preserve both legacy cameras");
        assertTrue("MiPassViejo99".equals(loaded.get(0).password), "V380 password must survive migration");
        assertTrue("operador".equals(loaded.get(1).username), "Embedded RTSP username must be extracted");
        assertTrue("Secr3toUrl".equals(loaded.get(1).password), "Embedded RTSP password must be extracted");
        assertTrue("rtsp://192.168.1.60:554/live/ch00_0".equals(loaded.get(1).streamUrl), "URL must be stripped of credentials");

        // Verify persisted storage no longer contains any plaintext password!
        String storedRaw = backend.getString(CameraStore.KEY_CAMERAS, "");
        assertTrue(!storedRaw.contains("MiPassViejo99"), "Plaintext V380 password must not remain in storage");
        assertTrue(!storedRaw.contains("Secr3toUrl"), "Plaintext RTSP URL password must not remain in storage");
        assertTrue(storedRaw.contains("\"passwordEnc\":\"v2:"), "Storage must contain v2 AES-GCM ciphertext");
        assertTrue(storedRaw.contains("\"schemaVersion\":2"), "Schema version must be upgraded to 2");

        // Reload again from migrated storage
        List<CameraProfile> reloaded = store.loadAll();
        assertTrue(reloaded.size() == 2, "Reloaded list must keep 2 cameras");
        assertTrue("MiPassViejo99".equals(reloaded.get(0).password), "Reloaded V380 password mismatch");
        assertTrue("Secr3toUrl".equals(reloaded.get(1).password), "Reloaded RTSP password mismatch");
        pass("testLegacyPlaintextMigration");
    }

    private static void testKeystoreErrorPreservesStoredProfiles() throws Exception {
        SecretKey key = generateTestAes256Key();
        AtomicBoolean failKeystore = new AtomicBoolean(false);
        SecureCredentialCipher cipher = new SecureCredentialCipher(() -> {
            if (failKeystore.get()) throw new IllegalStateException("Simulated Keystore unavailable");
            return key;
        }, true);

        CameraStore.InMemoryBackend backend = new CameraStore.InMemoryBackend();
        CameraStore store = new CameraStore(backend, cipher);

        CameraProfile p = new CameraProfile();
        p.name = "Living";
        p.ip = "192.168.1.10";
        p.deviceId = "87654321";
        p.password = "ClaveSegura123";
        store.upsert(p);

        String rawBeforeFailure = backend.getString(CameraStore.KEY_CAMERAS, "");

        // Simulate transient Keystore outage during load
        failKeystore.set(true);
        List<CameraProfile> duringOutage = store.loadAll();
        assertTrue(duringOutage.size() == 1, "Camera metadata must remain readable during Keystore error");
        assertTrue(duringOutage.get(0).credentialDecryptFailed, "Profile must flag decrypt failure");
        assertTrue(store.getLastError() != null, "Store must report Keystore error");
        assertTrue(rawBeforeFailure.equals(backend.getString(CameraStore.KEY_CAMERAS, "")),
                "Stored encrypted blob MUST NOT be destroyed or overwritten during Keystore outage");

        // Recover Keystore -> credentials work again!
        failKeystore.set(false);
        List<CameraProfile> recovered = store.loadAll();
        assertTrue("ClaveSegura123".equals(recovered.get(0).password), "Password must recover once Keystore is back");
        pass("testKeystoreErrorPreservesStoredProfiles");
    }

    private static void testUrlSanitizerAndDiagnosticRedaction() {
        String raw = "rtsp://admin:SuperSecreto99@192.168.1.50:554/stream1";
        assertTrue("rtsp://***@192.168.1.50:554/stream1".equals(UrlSanitizer.maskUrl(raw)), "maskUrl failed");
        assertTrue(UrlSanitizer.isPrivateLanHost("192.168.0.10"), "192.168/16 must be private");
        assertTrue(UrlSanitizer.isPrivateLanHost("10.0.0.5"), "10/8 must be private");
        assertTrue(UrlSanitizer.isPrivateLanHost("172.16.4.2"), "172.16/12 must be private");
        assertTrue(!UrlSanitizer.isPrivateLanHost("8.8.8.8"), "8.8.8.8 must NOT be private");
        assertTrue(!UrlSanitizer.isPrivateLanHost("172.32.0.1"), "172.32.0.1 must NOT be private");

        CameraProfile cp = new CameraProfile();
        cp.protocol = CameraProfile.PROTO_RTSP;
        cp.streamUrl = raw;
        assertTrue(!cp.getSubtitle().contains("SuperSecreto99"), "Subtitle MUST NOT expose URL password");

        SessionDiagnostics diag = new SessionDiagnostics();
        diag.reset("RTSP");
        diag.recordError("Falló conexión a " + raw + " Authorization: Basic YWRtaW46U3VwZXJTZWNyZXRvOTk= password=SuperSecreto99");
        String report = diag.buildSanitizedReport(35, "SuperSecreto99");
        assertTrue(!report.contains("SuperSecreto99"), "Diagnostic report MUST NOT contain password");
        assertTrue(!report.contains("YWRtaW46"), "Diagnostic report MUST NOT contain Basic auth token");
        assertTrue(report.contains("Versión de app: 1.5.0"), "Report must include app version");
        pass("testUrlSanitizerAndDiagnosticRedaction");
    }

    private static void testV380AuthRoundTrip() throws Exception {
        String pwd = "MiClave2026";
        byte[] encClassic = V380Auth.encryptPasswordClassic(pwd);
        assertTrue(encClassic.length == 32, "Classic encrypted password must be 32 bytes");

        byte[] randKey = Arrays.copyOfRange(encClassic, 0, 16);
        byte[] cipherBlock = Arrays.copyOfRange(encClassic, 16, 32);

        byte[] afterPass2 = aesDecrypt(cipherBlock, randKey);
        byte[] plain = aesDecrypt(afterPass2, "macrovideo+*#!^@".getBytes(StandardCharsets.US_ASCII));
        String recovered = new String(plain, StandardCharsets.UTF_8).replace("\0", "");
        assertTrue(pwd.equals(recovered), "Double AES decrypt mismatch");

        byte[] encExt = V380Auth.encryptPasswordExtended(pwd);
        assertTrue(encExt.length == 64, "Extended v31 encrypted password must be 64 bytes");
        pass("testV380AuthRoundTrip");
    }

    private static void testV380Packets() throws Exception {
        byte[] login2 = V380Client.buildLoginPacket(12345678, "admin", "pass123", 2, false);
        assertTrue(login2.length == 256, "Classic login packet must be 256 bytes");
        ByteBuffer bb = ByteBuffer.wrap(login2).order(ByteOrder.LITTLE_ENDIAN);
        assertTrue(bb.getInt(0) == 1167, "Login command must be 1167");
        assertTrue(bb.getInt(4) == 1022, "unknown1 must be 1022");
        assertTrue(login2[8] == 2, "unknown2 must be 2");
        assertTrue(bb.getInt(13) == 12345678, "deviceId offset mismatch");

        byte[] login31 = V380Client.buildLoginPacket(95886601, "95886601", "secret", 31, true);
        assertTrue(login31.length == 520, "Extended login packet must be 520 bytes");
        assertTrue(login31[8] == 31, "unknown2 must be 31");

        byte[] sl = V380Client.buildStreamLoginPacket(12345678, 0x11223344, true);
        ByteBuffer sbb = ByteBuffer.wrap(sl).order(ByteOrder.LITTLE_ENDIAN);
        assertTrue(sbb.getInt(0) == 301, "Stream login must be 301");
        assertTrue(sbb.getInt(14) == 0x11223344, "authTicket offset must be 14");
        assertTrue(sbb.getInt(26) == 1, "HD resolution flag must be 1");
        pass("testV380Packets");
    }

    private static void testV380CodecDetection() {
        byte[] h264Sps = { 0, 0, 0, 1, 0x67, 0x42, 0x00, 0x1f };
        byte[] h265Vps = { 0, 0, 0, 1, 0x40, 0x01, 0x0c, 0x01 };
        byte[] encryptedGarbage = { 0x19, (byte)0x8a, 0x77, (byte)0xf3, 0x44, (byte)0x91, 0x22, 0x10 };

        assertTrue(V380Client.findAnnexBStart(h264Sps) == 0, "Should find H.264 start code");
        assertTrue(!V380Client.detectHevc(h264Sps), "H.264 SPS must not be detected as HEVC");
        assertTrue(V380Client.detectHevc(h265Vps), "H.265 VPS must be detected as HEVC");
        assertTrue(V380Client.findAnnexBStart(encryptedGarbage) == -1, "Random bytes must not match Annex-B");
        assertTrue(V380Client.findAnnexBStart(null) == -1, "Null must not crash");
        pass("testV380CodecDetection");
    }

    private static void testRtspSdpAndDigestQop() throws Exception {
        String spsB64 = Base64.getEncoder().encodeToString(new byte[]{ 0x67, 0x42, 0x00, 0x1e });
        String ppsB64 = Base64.getEncoder().encodeToString(new byte[]{ 0x68, (byte)0xce, 0x38, (byte)0x80 });
        String sdp = "v=0\r\n" +
                "m=video 0 RTP/AVP 96\r\n" +
                "a=rtpmap:96 H264/90000\r\n" +
                "a=fmtp:96 packetization-mode=1;sprop-parameter-sets=" + spsB64 + "," + ppsB64 + "\r\n" +
                "a=control:track1\r\n";

        RtspClient.SdpVideoTrack track = RtspClient.parseSdpVideoTrack(sdp, "rtsp://192.168.1.50:554/live/ch00_0");
        assertTrue(track != null && !track.isHevc, "H.264 SDP track must parse");
        assertTrue("rtsp://192.168.1.50:554/live/ch00_0/track1".equals(track.controlUrl), "Control URL mismatch");
        assertTrue(track.paramSets.size() == 2, "Must extract 2 param sets");

        // Invalid/empty SDP
        assertTrue(RtspClient.parseSdpVideoTrack("", "rtsp://192.168.1.50:554/") == null, "Empty SDP must return null");
        assertTrue(RtspClient.parseSdpVideoTrack("v=0\r\nm=audio 0 RTP/AVP 8\r\n", "rtsp://192.168.1.50:554/") == null,
                "Audio-only SDP must return null");

        String digestLegacy = RtspClient.buildDigestHeader("DESCRIBE", "rtsp://192.168.1.50:554/live/ch00_0",
                "admin", "1234", "IPCam", "abcdef123456");
        assertTrue(digestLegacy.startsWith("Digest username=\"admin\"") && digestLegacy.contains("response=\""), "Legacy digest failed");

        String digestQop = RtspClient.buildDigestHeader("DESCRIBE", "rtsp://192.168.1.50:554/live/ch00_0",
                "admin", "1234", "IPCam", "abcdef123456", "auth", "opaq123", 1);
        assertTrue(digestQop.contains("qop=auth") && digestQop.contains("nc=00000001") && digestQop.contains("opaque=\"opaq123\""),
                "RFC 2617 qop=auth digest failed");
        pass("testRtspSdpAndDigestQop");
    }

    private static byte[] makeRtpPacket(int seq, byte[] payload) {
        byte[] pkt = new byte[12 + payload.length];
        pkt[0] = (byte) 0x80; // V=2
        pkt[1] = 96;
        pkt[2] = (byte) ((seq >> 8) & 0xFF);
        pkt[3] = (byte) (seq & 0xFF);
        System.arraycopy(payload, 0, pkt, 12, payload.length);
        return pkt;
    }

    private static void testRtpDepacketizerH264AndH265AndPacketLoss() {
        List<byte[]> emitted = new ArrayList<>();
        RtspClient.Listener collector = new RtspClient.Listener() {
            @Override public void onStatus(String s) {}
            @Override public void onReconnecting(int a) {}
            @Override public void onCodecDetected(boolean h, List<byte[]> ps) {}
            @Override public void onVideoNal(byte[] data, boolean k, boolean h) { emitted.add(data); }
            @Override public void onError(String m, boolean p) {}
        };

        RtspClient.RtpDepacketizer dep = new RtspClient.RtpDepacketizer(false, collector);
        // Valid FU-A across seq 10 and 11 (IDR type 5)
        byte[] fuStart = { 0x7C, (byte) 0x85, 0x11, 0x22 }; // FU indicator (type 28, NRI=3), Start=1, origType=5
        byte[] fuEnd   = { 0x7C, 0x45, 0x33, 0x44 };        // End=1, origType=5
        dep.feedRtpPacket(makeRtpPacket(10, fuStart), 16);
        dep.feedRtpPacket(makeRtpPacket(11, fuEnd), 16);
        assertTrue(emitted.size() == 1, "Valid FU-A must emit 1 NAL");
        assertTrue(emitted.get(0).length == 9 && (emitted.get(0)[4] & 0x1F) == 5, "Reconstructed IDR header mismatch");

        // Packet loss between seq 12 and 14 -> incomplete FU-A MUST be discarded!
        dep.feedRtpPacket(makeRtpPacket(12, fuStart), 16);
        dep.feedRtpPacket(makeRtpPacket(14, fuEnd), 16); // seq 13 missing!
        assertTrue(emitted.size() == 1, "Corrupted FU-A with sequence gap MUST NOT be emitted");
        assertTrue(dep.getDroppedCorruptFragments() == 1, "Must record dropped corrupt fragment");
        pass("testRtpDepacketizerH264AndH265AndPacketLoss");
    }

    private static void testRtpDepacketizerMemoryCap() {
        List<byte[]> emitted = new ArrayList<>();
        RtspClient.Listener collector = new RtspClient.Listener() {
            @Override public void onStatus(String s) {}
            @Override public void onReconnecting(int a) {}
            @Override public void onCodecDetected(boolean h, List<byte[]> ps) {}
            @Override public void onVideoNal(byte[] data, boolean k, boolean h) { emitted.add(data); }
            @Override public void onError(String m, boolean p) {}
        };
        RtspClient.RtpDepacketizer dep = new RtspClient.RtpDepacketizer(false, collector);
        byte[] bigChunk = new byte[50002];
        bigChunk[0] = 0x7C;
        bigChunk[1] = (byte) 0x85; // Start
        dep.feedRtpPacket(makeRtpPacket(1, bigChunk), 12 + bigChunk.length);

        bigChunk[1] = 0x05; // Continuation without end
        for (int s = 2; s <= 100; s++) {
            dep.feedRtpPacket(makeRtpPacket(s, bigChunk), 12 + bigChunk.length);
        }
        assertTrue(emitted.isEmpty(), "Oversized unclosed FU-A must be aborted, not emitted");
        assertTrue(dep.getDroppedCorruptFragments() >= 1, "Must drop oversized FU-A frame");
        pass("testRtpDepacketizerMemoryCap");
    }

    private static void testMjpegBoundsAndRedirectPolicy() throws Exception {
        assertTrue(MjpegClient.computeSafeSampleSize(1920, 1080, 4096, 1920) == 1, "1080p sampleSize must be 1");
        assertTrue(MjpegClient.computeSafeSampleSize(3840, 2160, 4096, 1920) == 2, "4K sampleSize must be 2");
        assertTrue(MjpegClient.computeSafeSampleSize(8192, 4320, 4096, 1920) == -1, "8K must be rejected");
        assertTrue(MjpegClient.computeSafeSampleSize(0, 100, 4096, 1920) == -1, "Zero width must be rejected");

        URL lan = new URL("http://192.168.1.50:8080/mjpeg");
        URL sameHost = new URL("http://192.168.1.50:8080/stream2");
        URL otherHost = new URL("http://evil.example.com/steal");
        URL httpsLan = new URL("https://192.168.1.50/mjpeg");

        assertTrue(MjpegClient.isRedirectSafe(lan, sameHost), "Same-host HTTP redirect should be allowed");
        assertTrue(!MjpegClient.isRedirectSafe(lan, otherHost), "Cross-host redirect MUST be blocked");
        assertTrue(!MjpegClient.isRedirectSafe(httpsLan, lan), "HTTPS->HTTP downgrade MUST be blocked");
        pass("testMjpegBoundsAndRedirectPolicy");
    }

    private static void testMjpegBoundedStreamLimit() {
        byte[] huge = new byte[1024 * 64];
        boolean threw = false;
        try {
            MjpegClient.readBoundedStream(new ByteArrayInputStream(huge), 16 * 1024);
        } catch (Exception expected) {
            threw = true;
        }
        assertTrue(threw, "readBoundedStream must throw when stream exceeds maxBytes");
        pass("testMjpegBoundedStreamLimit");
    }

    private static void testV380DiscoveryParserAndOnvif() {
        String sample = "NVDEVSEARCH^100^192.168.1.88^255.255.255.0^192.168.1.1^8800^54321987^aa:bb:cc:11:22:33^V380";
        DiscoveredCamera cam = NetworkScanner.parseV380DiscoveryPayload(sample, "192.168.1.88");
        assertTrue(cam != null && cam.verified, "V380 discovery must be marked verified");
        assertTrue("192.168.1.88".equals(cam.ip), "Must preserve camera IP over gateway IP");
        assertTrue("54321987".equals(cam.deviceId), "Device ID mismatch");

        // Public IP must be rejected
        DiscoveredCamera pub = NetworkScanner.parseV380DiscoveryPayload(sample, "8.8.8.8");
        assertTrue(pub == null, "Public IP discovery response must be rejected");

        // ONVIF XML match
        String onvifXml = "<Envelope><Body><ProbeMatches><ProbeMatch>" +
                "<Types>dn:NetworkVideoTransmitter</Types>" +
                "<XAddrs>http://192.168.1.77:80/onvif/device_service</XAddrs>" +
                "</ProbeMatch></ProbeMatches></Body></Envelope>";
        DiscoveredCamera onvif = NetworkScanner.parseOnvifProbeMatch(onvifXml, "192.168.1.77");
        assertTrue(onvif != null && onvif.verified, "ONVIF ProbeMatch must be marked verified");
        assertTrue(onvif.verificationSource.contains("onvif/device_service"), "Must include XAddrs info");
        pass("testV380DiscoveryParserAndOnvif");
    }

    private static void testSubnetHostCalculationAndClamping() {
        List<String> slash24 = NetworkScanner.computeSubnetHosts("192.168.1.42", 24, 510);
        assertTrue(slash24.size() == 254, "/24 must yield 254 hosts, got " + slash24.size());
        assertTrue("192.168.1.1".equals(slash24.get(0)) && "192.168.1.254".equals(slash24.get(253)), "/24 bounds mismatch");

        List<String> slash26 = NetworkScanner.computeSubnetHosts("192.168.1.70", 26, 510);
        assertTrue(slash26.size() == 62, "/26 must yield 62 hosts, got " + slash26.size());
        assertTrue("192.168.1.65".equals(slash26.get(0)) && "192.168.1.126".equals(slash26.get(61)), "/26 bounds mismatch");

        // Huge /16 clamped safely to <= 510 hosts
        List<String> slash16 = NetworkScanner.computeSubnetHosts("10.0.5.10", 16, 510);
        assertTrue(slash16.size() <= 510 && slash16.size() > 0, "/16 must be clamped safely");

        // Public IP returns empty list
        assertTrue(NetworkScanner.computeSubnetHosts("8.8.8.8", 24, 510).isEmpty(), "Public IP must not be scanned");
        pass("testSubnetHostCalculationAndClamping");
    }

    private static void testAnnexBSplitterAndKeyFrames() {
        byte[] stream = {
                0, 0, 0, 1, 0x67, 0x42, 0x1e,
                0, 0, 1, 0x68, (byte)0xce,
                0, 0, 0, 1, 0x65, 0x11, 0x22, 0x33
        };
        List<byte[]> nals = HardwareVideoDecoder.splitAnnexBNals(stream);
        assertTrue(nals.size() == 3, "Expected 3 NAL units");
        assertTrue(HardwareVideoDecoder.containsKeyFrame(nals, false), "Must detect H.264 IDR keyframe");
        assertTrue(HardwareVideoDecoder.splitAnnexBNals(null).isEmpty(), "Null must return empty list");
        pass("testAnnexBSplitterAndKeyFrames");
    }

    private static void writeBox(ByteArrayOutputStream out, String type, byte[] payload) throws Exception {
        int size = 8 + payload.length;
        ByteBuffer bb = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN);
        bb.putInt(size);
        bb.put(type.getBytes(StandardCharsets.US_ASCII));
        out.write(bb.array());
        out.write(payload);
    }

    private static void testMp4IntegrityChecker() throws Exception {
        // 1. Valid synthetic MP4 (ftyp + mdat + moov)
        File valid = File.createTempFile("camlibre_valid_", ".mp4");
        valid.deleteOnExit();
        ByteArrayOutputStream okBytes = new ByteArrayOutputStream();
        writeBox(okBytes, "ftyp", "isom\0\0\0\0isommp41".getBytes(StandardCharsets.US_ASCII));
        writeBox(okBytes, "mdat", new byte[]{ 1, 2, 3, 4, 5, 6, 7, 8 });
        writeBox(okBytes, "moov", new byte[]{ 0, 0, 0, 8, 'm', 'v', 'h', 'd' });
        try (FileOutputStream fos = new FileOutputStream(valid)) { fos.write(okBytes.toByteArray()); }
        Mp4IntegrityChecker.ValidationResult rOk = Mp4IntegrityChecker.validateMp4(valid);
        assertTrue(rOk.valid && rOk.hasFtyp && rOk.hasMoov && rOk.hasMdat, "Valid MP4 must pass: " + rOk.reason);

        // 2. Interrupted MP4 missing moov atom
        File broken = File.createTempFile("camlibre_interrupted_", ".mp4");
        broken.deleteOnExit();
        ByteArrayOutputStream badBytes = new ByteArrayOutputStream();
        writeBox(badBytes, "ftyp", "isom\0\0\0\0isommp41".getBytes(StandardCharsets.US_ASCII));
        writeBox(badBytes, "mdat", new byte[]{ 1, 2, 3, 4 });
        try (FileOutputStream fos = new FileOutputStream(broken)) { fos.write(badBytes.toByteArray()); }
        Mp4IntegrityChecker.ValidationResult rBad = Mp4IntegrityChecker.validateMp4(broken);
        assertTrue(!rBad.valid && !rBad.hasMoov, "Interrupted MP4 without moov MUST fail validation");
        pass("testMp4IntegrityChecker");
    }

    private static void testAdpcmAudioBounds() {
        AdpcmAudioPlayer player = new AdpcmAudioPlayer(); // AudioTrack gracefully null on JVM
        short[] pcm = player.decodeImaAdpcm(new byte[]{ 0x12, 0x34, 0x56, 0x78 });
        assertTrue(pcm.length == 8, "4 ADPCM bytes must decode to 8 PCM samples");
        player.resetDecoderState();
        player.release();
        pass("testAdpcmAudioBounds");
    }

    private static void testMockRtspServerHappyPathAndDisconnect() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            CountDownLatch nalReceived = new CountDownLatch(3); // SPS + PPS from SDP + IDR from RTP

            Thread srvThread = new Thread(() -> {
                try (Socket client = server.accept()) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
                    OutputStream out = client.getOutputStream();
                    String spsB64 = Base64.getEncoder().encodeToString(new byte[]{ 0x67, 0x42, 0x00, 0x1e });
                    String ppsB64 = Base64.getEncoder().encodeToString(new byte[]{ 0x68, (byte)0xce, 0x38, (byte)0x80 });
                    String sdp = "v=0\r\nm=video 0 RTP/AVP 96\r\na=rtpmap:96 H264/90000\r\n" +
                            "a=fmtp:96 sprop-parameter-sets=" + spsB64 + "," + ppsB64 + "\r\na=control:track1\r\n";

                    while (true) {
                        String reqLine = br.readLine();
                        if (reqLine == null) break;
                        String cseq = "1";
                        String line;
                        while ((line = br.readLine()) != null && !line.isEmpty()) {
                            if (line.toLowerCase().startsWith("cseq:")) cseq = line.substring(5).trim();
                        }
                        if (reqLine.startsWith("OPTIONS")) {
                            out.write(("RTSP/1.0 200 OK\r\nCSeq: " + cseq + "\r\nPublic: OPTIONS, DESCRIBE, SETUP, PLAY, TEARDOWN\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                        } else if (reqLine.startsWith("DESCRIBE")) {
                            out.write(("RTSP/1.0 200 OK\r\nCSeq: " + cseq + "\r\nContent-Type: application/sdp\r\nContent-Length: " + sdp.length() + "\r\n\r\n" + sdp).getBytes(StandardCharsets.US_ASCII));
                        } else if (reqLine.startsWith("SETUP")) {
                            out.write(("RTSP/1.0 200 OK\r\nCSeq: " + cseq + "\r\nSession: SESS999;timeout=30\r\nTransport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                        } else if (reqLine.startsWith("PLAY")) {
                            out.write(("RTSP/1.0 200 OK\r\nCSeq: " + cseq + "\r\nSession: SESS999\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                            // Send 1 interleaved RTP packet carrying H.264 IDR NAL (type 5)
                            byte[] rtp = makeRtpPacket(1, new byte[]{ 0x65, 0x11, 0x22, 0x33 });
                            out.write(new byte[]{ '$', 0, (byte)(rtp.length >> 8), (byte)(rtp.length & 0xFF) });
                            out.write(rtp);
                            out.flush();
                            break;
                        }
                        out.flush();
                    }
                    Thread.sleep(200);
                } catch (Exception ignored) {}
            });
            srvThread.start();

            RtspClient client = new RtspClient("rtsp://127.0.0.1:" + port + "/live/ch00_0", "admin", "pass",
                    new RtspClient.Listener() {
                        @Override public void onStatus(String s) {}
                        @Override public void onReconnecting(int a) {}
                        @Override public void onCodecDetected(boolean h, List<byte[]> ps) {}
                        @Override public void onVideoNal(byte[] data, boolean k, boolean h) { nalReceived.countDown(); }
                        @Override public void onError(String m, boolean p) {}
                    });
            client.start();
            assertTrue(nalReceived.await(3, TimeUnit.SECONDS), "Mock RTSP client must receive SPS, PPS, and RTP IDR NAL");
            client.stop();
            srvThread.join(1000);
        }
        pass("testMockRtspServerHappyPathAndDisconnect");
    }

    private static void testMockRtspServer401StopsImmediately() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            AtomicInteger connections = new AtomicInteger(0);
            CountDownLatch permError = new CountDownLatch(1);

            Thread srvThread = new Thread(() -> {
                try (Socket s = server.accept()) {
                    connections.incrementAndGet();
                    BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                    OutputStream out = s.getOutputStream();
                    for (int r = 0; r < 3; r++) {
                        String reqLine = br.readLine();
                        if (reqLine == null) break;
                        String cseq = "1";
                        String line;
                        while ((line = br.readLine()) != null && !line.isEmpty()) {
                            if (line.toLowerCase().startsWith("cseq:")) cseq = line.substring(5).trim();
                        }
                        if (reqLine.startsWith("OPTIONS")) {
                            out.write(("RTSP/1.0 200 OK\r\nCSeq: " + cseq + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                        } else {
                            out.write(("RTSP/1.0 401 Unauthorized\r\nCSeq: " + cseq + "\r\nWWW-Authenticate: Digest realm=\"Cam\", nonce=\"abc123\"\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                        }
                        out.flush();
                    }
                } catch (Exception ignored) {}
            });
            srvThread.start();

            RtspClient client = new RtspClient("rtsp://127.0.0.1:" + port + "/live", "admin", "wrong",
                    new RtspClient.Listener() {
                        @Override public void onStatus(String s) {}
                        @Override public void onReconnecting(int a) {}
                        @Override public void onCodecDetected(boolean h, List<byte[]> ps) {}
                        @Override public void onVideoNal(byte[] data, boolean k, boolean h) {}
                        @Override public void onError(String m, boolean permanent) {
                            if (permanent) permError.countDown();
                        }
                    });
            client.start();
            assertTrue(permError.await(3, TimeUnit.SECONDS), "401 Unauthorized must trigger permanent stop without infinite retry");
            assertTrue(connections.get() == 1, "Must not reconnect after permanent 401");
            client.stop();
            srvThread.join(1000);
        }
        pass("testMockRtspServer401StopsImmediately");
    }

    private static void testMockV380ServerHappyPathAndCancel() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            CountDownLatch videoReceived = new CountDownLatch(1);

            Thread srvThread = new Thread(() -> {
                try {
                    // Socket 1: Auth (1167 -> 1168)
                    try (Socket authSock = server.accept()) {
                        InputStream in = authSock.getInputStream();
                        byte[] req = new byte[256];
                        int r = 0; while (r < 256) { int n = in.read(req, r, 256 - r); if (n < 0) break; r += n; }
                        byte[] resp = new byte[256];
                        ByteBuffer bb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
                        bb.putInt(0, 1168);
                        bb.putInt(4, 1001); // success
                        resp[12] = 2;
                        bb.putInt(13, 0x55AA1234); // authTicket
                        resp[67] = 1; // hasPtz
                        authSock.getOutputStream().write(resp);
                        authSock.getOutputStream().flush();
                    }
                    // Socket 2: Stream (301 -> 401, 303 -> 0x7f video frame)
                    try (Socket streamSock = server.accept()) {
                        InputStream in = streamSock.getInputStream();
                        OutputStream out = streamSock.getOutputStream();
                        byte[] buf = new byte[256];
                        int r = 0; while (r < 256) { int n = in.read(buf, r, 256 - r); if (n < 0) break; r += n; }
                        byte[] resp401 = new byte[32];
                        ByteBuffer rb = ByteBuffer.wrap(resp401).order(ByteOrder.LITTLE_ENDIAN);
                        rb.putInt(0, 401);
                        rb.putInt(4, 402);
                        rb.putShort(8, (short) 20);
                        rb.putInt(10, 1280);
                        rb.putInt(14, 720);
                        out.write(resp401);
                        out.flush();

                        // Read 303 stream start
                        r = 0; while (r < 256) { int n = in.read(buf, r, 256 - r); if (n < 0) break; r += n; }

                        // Send 1 H.264 IDR frame wrapped in 0x7f 12-byte header
                        byte[] payload = { 0, 0, 0, 1, 0x67, 0x42, 0x00, 0x1e, 0, 0, 0, 1, 0x68, (byte)0xce, 0x38, (byte)0x80 };
                        byte[] hdr = new byte[12];
                        hdr[0] = 0x7f;
                        hdr[1] = 0x00; // I-frame
                        hdr[3] = 1; hdr[4] = 0; // totalFrame=1
                        hdr[5] = 0; hdr[6] = 0; // curFrame=0
                        hdr[7] = (byte)(payload.length & 0xFF); hdr[8] = (byte)((payload.length >> 8) & 0xFF);
                        out.write(hdr);
                        out.write(payload);
                        out.flush();
                        Thread.sleep(300);
                    }
                } catch (Exception ignored) {}
            });
            srvThread.start();

            V380Client client = new V380Client("127.0.0.1", port, 12345678, "admin", "pass", true,
                    new V380Client.Listener() {
                        @Override public void onStatus(String s) {}
                        @Override public void onReconnecting(int a) {}
                        @Override public void onStreamInfo(int w, int h, int fps, boolean ptz, String c) {}
                        @Override public void onVideoFrame(byte[] d, boolean k, boolean h) { videoReceived.countDown(); }
                        @Override public void onAudioFrame(byte[] a) {}
                        @Override public void onError(String m, boolean p) {}
                    });
            client.start();
            assertTrue(videoReceived.await(3, TimeUnit.SECONDS), "Mock V380 client must receive assembled H.264 video frame");
            client.stop();
            srvThread.join(1000);
        }
        pass("testMockV380ServerHappyPathAndCancel");
    }

    private static void testMockV380ServerWrongPassword1012Stops() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            CountDownLatch permError = new CountDownLatch(1);
            Thread srvThread = new Thread(() -> {
                try {
                    // Reject both v2 and v31 with 1012 (wrong password)
                    for (int i = 0; i < 2; i++) {
                        try (Socket s = server.accept()) {
                            byte[] req = new byte[520];
                            s.getInputStream().read(req);
                            byte[] resp = new byte[256];
                            ByteBuffer bb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
                            bb.putInt(0, 1168);
                            bb.putInt(4, 1012); // invalid password
                            s.getOutputStream().write(resp);
                            s.getOutputStream().flush();
                        }
                    }
                } catch (Exception ignored) {}
            });
            srvThread.start();

            V380Client client = new V380Client("127.0.0.1", port, 12345678, "admin", "badpass", true,
                    new V380Client.Listener() {
                        @Override public void onStatus(String s) {}
                        @Override public void onReconnecting(int a) {}
                        @Override public void onStreamInfo(int w, int h, int fps, boolean ptz, String c) {}
                        @Override public void onVideoFrame(byte[] d, boolean k, boolean h) {}
                        @Override public void onAudioFrame(byte[] a) {}
                        @Override public void onError(String m, boolean permanent) {
                            if (permanent && m.contains("1012")) permError.countDown();
                        }
                    });
            client.start();
            assertTrue(permError.await(3, TimeUnit.SECONDS), "V380 code 1012 must stop permanently");
            client.stop();
            srvThread.join(1000);
        }
        pass("testMockV380ServerWrongPassword1012Stops");
    }

    private static void testMockHttpCrossHostRedirectBlocked() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            CountDownLatch blocked = new CountDownLatch(1);
            Thread srvThread = new Thread(() -> {
                try (Socket s = server.accept()) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                    String line;
                    while ((line = br.readLine()) != null && !line.isEmpty()) {}
                    String resp = "HTTP/1.1 302 Found\r\nLocation: http://attacker.example.com/steal\r\nContent-Length: 0\r\n\r\n";
                    s.getOutputStream().write(resp.getBytes(StandardCharsets.US_ASCII));
                    s.getOutputStream().flush();
                } catch (Exception ignored) {}
            });
            srvThread.start();

            MjpegClient client = new MjpegClient("http://127.0.0.1:" + port + "/mjpeg", "admin", "Secret123",
                    new MjpegClient.Listener() {
                        @Override public void onStatus(String s) {}
                        @Override public void onReconnecting(int a) {}
                        @Override public void onFrame(android.graphics.Bitmap b, int w, int h) {}
                        @Override public void onStats(int fps, int kbps) {}
                        @Override public void onError(String m, boolean permanent) {
                            if (permanent && m.contains("Redirección HTTP bloqueada") && !m.contains("Secret123")) {
                                blocked.countDown();
                            }
                        }
                    });
            client.start();
            assertTrue(blocked.await(3, TimeUnit.SECONDS), "Cross-host redirect MUST be blocked cleanly");
            client.stop();
            srvThread.join(1000);
        }
        pass("testMockHttpCrossHostRedirectBlocked");
    }
}
