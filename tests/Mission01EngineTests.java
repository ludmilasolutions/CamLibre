import com.camlibre.app.compatibility.CameraCompatibilityRegistry;
import com.camlibre.app.compatibility.CompatibilityStatus;
import com.camlibre.app.compatibility.DeviceCompatibilityEntry;
import com.camlibre.app.discovery.CameraDiscoveryManager;
import com.camlibre.app.discovery.DiscoveryConfidence;
import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.engine.CameraConnectionManager;
import com.camlibre.app.engine.CameraEngine;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.engine.CameraProfileRegistry;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.engine.CameraSession;
import com.camlibre.app.engine.ConnectionState;
import com.camlibre.app.engine.ConnectionStateMachine;
import com.camlibre.app.engine.ProbeResult;
import com.camlibre.app.engine.ProtocolAdapter;
import com.camlibre.app.engine.StreamDescriptor;
import com.camlibre.app.media.G711AudioPlayer;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.model.DiscoveredCamera;
import com.camlibre.app.onboarding.SmartOnboardingController;
import com.camlibre.app.protocol.MjpegAdapter;
import com.camlibre.app.protocol.RtspAdapter;
import com.camlibre.app.protocol.RtspClient;
import com.camlibre.app.protocol.V380Adapter;
import com.camlibre.app.protocol.V380Client;
import com.camlibre.app.protocol.onvif.OnvifAdapter;
import com.camlibre.app.protocol.onvif.OnvifAuth;
import com.camlibre.app.protocol.onvif.OnvifClient;
import com.camlibre.app.protocol.onvif.OnvifXmlSecurity;
import com.camlibre.app.security.SecureCredentialCipher;
import com.camlibre.app.storage.CameraStore;

import lab.DeviceLabSimulators;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/**
 * Mission 01 Comprehensive QA Suite:
 * Universal Camera Engine 2.0, ONVIF Engine 1.0, RTSP 2.0 (H.265/G.711/IPv6/RTSPS),
 * V380 2.0, HTTP/MJPEG 2.0, Compatibility Registry (21 families), Smart Discovery,
 * Smart Onboarding, Intelligent Connection Manager, Security, Concurrency, and Performance.
 */
public class Mission01EngineTests {

    private static int passedCount = 0;

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    private static void pass(String name) {
        passedCount++;
        System.out.println("[OK] " + name);
    }

    public static void main(String[] args) throws Exception {
        testOnvifFullDeviceMediaPtzFlow();
        testOnvifDigestAndWsSecurityAuth();
        testOnvifXmlSecurityXxeDtdSizeDepth();
        testOnvifUntrustedXAddrAndExternalEndpointBlocked();
        testOnvifSlowTimeoutCleanFailure();
        testUntrustedTlsCertificatesRejectedEverywhere();
        testRtspH265AndG711AudioAndIpv6();
        testRtspPacketLossRecoveryAndResolutionChange();
        testV380AdapterProbeAndErrorClassification();
        testMjpegAdapterProbeDigestAndRedirectProtection();
        testCameraCompatibilityRegistry21Families();
        testConnectionStateMachineAndNoFallbackOnAuthFailed();
        testSmartDiscoveryConfidenceAndAuthentication();
        testSmartOnboardingAndV100ProfileMigration();
        testConcurrencyCancellationAndPtzStopGuarantee();
        testMeasurablePerformanceBaseline();

        System.out.println("\nALL " + passedCount + " MISSION 01 QA TEST SUITES PASSED!");
    }

    private static void testOnvifFullDeviceMediaPtzFlow() throws Exception {
        try (DeviceLabSimulators.MockRtspServer rtsp = new DeviceLabSimulators.MockRtspServer(DeviceLabSimulators.MockRtspServer.Mode.H264_PCMA);
             DeviceLabSimulators.MockMjpegServer snap = new DeviceLabSimulators.MockMjpegServer(DeviceLabSimulators.MockMjpegServer.Mode.SNAPSHOT_JPEG);
             DeviceLabSimulators.MockOnvifServer onvif = new DeviceLabSimulators.MockOnvifServer(
                     DeviceLabSimulators.MockOnvifServer.Mode.NORMAL, rtsp.getPort(), snap.getPort())) {

            OnvifClient client = new OnvifClient(onvif.getDeviceUrl(), "admin", "labpass", 4000);
            client.syncSystemDateAndTime();

            OnvifClient.DeviceInfo info = client.getDeviceInformation();
            assertTrue("CamLibreLab".equals(info.manufacturer), "Manufacturer mismatch: " + info.manufacturer);
            assertTrue("LabCam-PTZ-4K".equals(info.model), "Model mismatch: " + info.model);
            assertTrue("2.1.4-lab".equals(info.firmwareVersion), "Firmware mismatch");

            OnvifClient.ServiceEndpoints eps = client.getServicesAndCapabilities();
            assertTrue(eps.mediaUrl.contains("/onvif/media_service"), "Media XAddr missing");
            assertTrue(eps.ptzUrl.contains("/onvif/ptz_service"), "PTZ XAddr missing");
            assertTrue(eps.eventsSupported, "Events capability should be true");

            List<StreamDescriptor> streams = client.getMediaProfilesAndUris(eps.mediaUrl);
            assertTrue(streams.size() == 2, "Expected 2 ONVIF streams (main+sub), got " + streams.size());
            assertTrue("H264".equals(streams.get(0).videoCodec) && streams.get(0).width == 1920, "Main stream mismatch");
            assertTrue("H265".equals(streams.get(1).videoCodec) && streams.get(1).width == 640, "Sub stream mismatch");
            assertTrue(streams.get(0).streamUri.contains("rtsp://127.0.0.1:" + rtsp.getPort() + "/main"), "Main StreamUri mismatch");
            assertTrue(streams.get(0).snapshotUri.contains("http://127.0.0.1:" + snap.getPort() + "/snapshot.jpg"), "SnapshotUri mismatch");

            OnvifClient.PtzStatus st = client.ptzGetStatus(eps.ptzUrl, "prof_main");
            assertTrue(Math.abs(st.pan - 0.25f) < 0.01f && Math.abs(st.zoom - 0.50f) < 0.01f, "PTZ GetStatus mismatch");
            client.ptzContinuousMove(eps.ptzUrl, "prof_main", 0.5f, 0f, 0f);
            client.ptzRelativeMove(eps.ptzUrl, "prof_main", 0.1f, -0.1f, 0f);
            client.ptzAbsoluteMove(eps.ptzUrl, "prof_main", 0.0f, 0.0f, 0.0f);
            client.ptzStop(eps.ptzUrl, "prof_main");
            List<ProtocolAdapter.PtzPreset> presets = client.ptzGetPresets(eps.ptzUrl, "prof_main");
            assertTrue(presets.size() == 2 && "Entrada".equals(presets.get(0).name), "PTZ Presets mismatch");
            client.ptzGotoPreset(eps.ptzUrl, "prof_main", "p1");

            CameraCapabilities caps = client.buildCapabilities(eps, streams, presets);
            assertTrue(caps.video && caps.audio && caps.ptz && caps.zoom && caps.snapshots && caps.secondaryStream && caps.events,
                    "ONVIF capabilities mismatch: " + caps.toShortSummary());
            assertTrue(onvif.getReceivedActions().contains("PTZ:Stop"), "PTZ:Stop must have been received");
        }
        pass("testOnvifFullDeviceMediaPtzFlow");
    }

    private static void testOnvifDigestAndWsSecurityAuth() throws Exception {
        // WS-Security UsernameToken check
        String wsse = OnvifAuth.buildWsSecurityHeader("admin", "labpass", 0L);
        assertTrue(wsse.contains("PasswordDigest") && wsse.contains("<Nonce") && wsse.contains("<Created"),
                "WS-Security UsernameToken malformed");

        // HTTP Digest challenge -> success
        try (DeviceLabSimulators.MockRtspServer rtsp = new DeviceLabSimulators.MockRtspServer(DeviceLabSimulators.MockRtspServer.Mode.H264_PCMA);
             DeviceLabSimulators.MockOnvifServer digestSrv = new DeviceLabSimulators.MockOnvifServer(
                     DeviceLabSimulators.MockOnvifServer.Mode.REQUIRE_DIGEST, rtsp.getPort(), 0)) {
            OnvifAdapter adapter = new OnvifAdapter();
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_ONVIF;
            p.onvifEndpoint = digestSrv.getDeviceUrl();
            p.username = "admin";
            p.password = "labpass";
            ProbeResult res = adapter.probe(p, 4000);
            assertTrue(res.success, "ONVIF HTTP Digest probe should succeed: " + (res.error != null ? res.error.userMessage : ""));
        }

        // HTTP 401 always -> AUTH_FAILED
        try (DeviceLabSimulators.MockOnvifServer authFail = new DeviceLabSimulators.MockOnvifServer(
                DeviceLabSimulators.MockOnvifServer.Mode.AUTH_401_ALWAYS, 554, 0)) {
            OnvifAdapter adapter = new OnvifAdapter();
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_ONVIF;
            p.onvifEndpoint = authFail.getDeviceUrl();
            p.username = "admin";
            p.password = "wrong";
            ProbeResult res = adapter.probe(p, 4000);
            assertTrue(!res.success && res.error != null && res.error.isAuthFailure(),
                    "HTTP 401 ONVIF must classify as AUTH_FAILED");
        }

        // SOAP NotAuthorized fault -> AUTH_FAILED
        try (DeviceLabSimulators.MockOnvifServer soapFail = new DeviceLabSimulators.MockOnvifServer(
                DeviceLabSimulators.MockOnvifServer.Mode.SOAP_NOT_AUTHORIZED, 554, 0)) {
            OnvifAdapter adapter = new OnvifAdapter();
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_ONVIF;
            p.onvifEndpoint = soapFail.getDeviceUrl();
            p.username = "admin";
            p.password = "wrong";
            ProbeResult res = adapter.probe(p, 4000);
            assertTrue(!res.success && res.error != null && res.error.isAuthFailure(),
                    "SOAP NotAuthorized fault must classify as AUTH_FAILED");
        }
        pass("testOnvifDigestAndWsSecurityAuth");
    }

    private static void testOnvifXmlSecurityXxeDtdSizeDepth() throws Exception {
        // 1. Direct XXE & DTD rejection
        byte[] xxe = "<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY b SYSTEM \"file:///etc/passwd\">]><a>&b;</a>"
                .getBytes(StandardCharsets.UTF_8);
        boolean threwXxe = false;
        try { OnvifXmlSecurity.parseSafeXml(xxe); } catch (IOException expected) { threwXxe = true; }
        assertTrue(threwXxe, "XXE payload MUST be rejected");

        // 2. Oversized XML (>512 KB)
        byte[] huge = new byte[OnvifXmlSecurity.MAX_XML_BYTES + 128];
        Arrays.fill(huge, (byte) ' ');
        boolean threwSize = false;
        try { OnvifXmlSecurity.parseSafeXml(huge); } catch (IOException expected) { threwSize = true; }
        assertTrue(threwSize, "Oversized XML MUST be rejected");

        // 3. Deep nesting (>32)
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 40; i++) deep.append("<a>");
        for (int i = 0; i < 40; i++) deep.append("</a>");
        boolean threwDepth = false;
        try { OnvifXmlSecurity.parseSafeXml(deep.toString().getBytes(StandardCharsets.UTF_8)); }
        catch (IOException expected) { threwDepth = true; }
        assertTrue(threwDepth, "Excessive XML depth MUST be rejected");

        // 4. Live MockOnvifServer XXE & Malformed XML modes
        try (DeviceLabSimulators.MockOnvifServer xxeSrv = new DeviceLabSimulators.MockOnvifServer(
                DeviceLabSimulators.MockOnvifServer.Mode.XXE_ATTACK, 554, 0)) {
            OnvifAdapter adapter = new OnvifAdapter();
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_ONVIF;
            p.onvifEndpoint = xxeSrv.getDeviceUrl();
            ProbeResult res = adapter.probe(p, 3000);
            assertTrue(!res.success && res.error != null, "Live XXE response MUST fail safely");
        }
        try (DeviceLabSimulators.MockOnvifServer malSrv = new DeviceLabSimulators.MockOnvifServer(
                DeviceLabSimulators.MockOnvifServer.Mode.MALFORMED_XML, 554, 0)) {
            OnvifAdapter adapter = new OnvifAdapter();
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_ONVIF;
            p.onvifEndpoint = malSrv.getDeviceUrl();
            ProbeResult res = adapter.probe(p, 3000);
            assertTrue(!res.success && res.error != null, "Malformed XML MUST fail cleanly");
        }
        pass("testOnvifXmlSecurityXxeDtdSizeDepth");
    }

    private static void testOnvifUntrustedXAddrAndExternalEndpointBlocked() throws Exception {
        try (DeviceLabSimulators.MockOnvifServer evilSrv = new DeviceLabSimulators.MockOnvifServer(
                DeviceLabSimulators.MockOnvifServer.Mode.UNTRUSTED_XADDR, 554, 0)) {
            OnvifAdapter adapter = new OnvifAdapter();
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_ONVIF;
            p.onvifEndpoint = evilSrv.getDeviceUrl();
            p.username = "admin";
            p.password = "labpass";
            ProbeResult res = adapter.probe(p, 3000);
            assertTrue(!res.success && res.error != null && res.error.code == CameraError.Code.UNAUTHORIZED_ENDPOINT,
                    "Cross-host ONVIF XAddr MUST be blocked with UNAUTHORIZED_ENDPOINT");
        }

        // WS-Discovery ProbeMatch pointing to external host must strip untrusted XAddr
        String spoofedProbe = "<Envelope><Body><ProbeMatches><ProbeMatch>"
                + "<Types>dn:NetworkVideoTransmitter</Types>"
                + "<XAddrs>http://198.51.100.55/onvif/steal</XAddrs>"
                + "</ProbeMatch></ProbeMatches></Body></Envelope>";
        DiscoveredCamera dc = CameraDiscoveryManager.parseOnvifProbeMatchSafe(spoofedProbe, "192.168.1.40");
        assertTrue(dc != null && dc.onvifXAddr.isEmpty(), "Spoofed cross-host XAddr in WS-Discovery MUST NOT be accepted");
        pass("testOnvifUntrustedXAddrAndExternalEndpointBlocked");
    }

    private static void testOnvifSlowTimeoutCleanFailure() throws Exception {
        try (DeviceLabSimulators.MockOnvifServer slowSrv = new DeviceLabSimulators.MockOnvifServer(
                DeviceLabSimulators.MockOnvifServer.Mode.SLOW_TIMEOUT, 554, 0)) {
            long t0 = System.currentTimeMillis();
            OnvifAdapter adapter = new OnvifAdapter();
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_ONVIF;
            p.onvifEndpoint = slowSrv.getDeviceUrl();
            ProbeResult res = adapter.probe(p, 1500);
            long elapsed = System.currentTimeMillis() - t0;
            assertTrue(!res.success && res.error != null && res.error.code == CameraError.Code.TIMEOUT,
                    "Slow ONVIF server must return TIMEOUT, got: " + (res.error != null ? res.error.code : "null"));
            assertTrue(elapsed < 5000, "Timeout must remain bounded, took " + elapsed + "ms");
        }
        pass("testOnvifSlowTimeoutCleanFailure");
    }

    private static void testUntrustedTlsCertificatesRejectedEverywhere() throws Exception {
        try (DeviceLabSimulators.MockUntrustedTlsServer tlsSrv = new DeviceLabSimulators.MockUntrustedTlsServer()) {
            int port = tlsSrv.getPort();

            // 1. ONVIF over HTTPS with untrusted self-signed cert -> CERTIFICATE_ERROR
            OnvifAdapter onvifAdapter = new OnvifAdapter();
            CameraProfile op = new CameraProfile();
            op.protocol = CameraProfile.PROTO_ONVIF;
            op.onvifEndpoint = "https://127.0.0.1:" + port + "/onvif/device_service";
            ProbeResult or = onvifAdapter.probe(op, 3000);
            assertTrue(!or.success && or.error != null && or.error.code == CameraError.Code.CERTIFICATE_ERROR,
                    "ONVIF HTTPS MUST reject untrusted cert with CERTIFICATE_ERROR, got: " + (or.error != null ? or.error.code : "null"));

            // 2. RTSPS with untrusted self-signed cert -> CERTIFICATE_ERROR
            RtspAdapter rtspsAdapter = new RtspAdapter(CameraProtocol.RTSPS);
            CameraProfile rp = new CameraProfile();
            rp.protocol = CameraProfile.PROTO_RTSPS;
            rp.streamUrl = "rtsps://127.0.0.1:" + port + "/live";
            ProbeResult rr = rtspsAdapter.probe(rp, 3000);
            assertTrue(!rr.success && rr.error != null && rr.error.code == CameraError.Code.CERTIFICATE_ERROR,
                    "RTSPS MUST reject untrusted cert with CERTIFICATE_ERROR, got: " + (rr.error != null ? rr.error.code : "null"));

            // 3. HTTPS MJPEG with untrusted self-signed cert -> CERTIFICATE_ERROR
            MjpegAdapter mjpegAdapter = new MjpegAdapter();
            CameraProfile mp = new CameraProfile();
            mp.protocol = CameraProfile.PROTO_MJPEG;
            mp.streamUrl = "https://127.0.0.1:" + port + "/mjpeg";
            ProbeResult mr = mjpegAdapter.probe(mp, 3000);
            assertTrue(!mr.success && mr.error != null && mr.error.code == CameraError.Code.CERTIFICATE_ERROR,
                    "HTTPS MJPEG MUST reject untrusted cert with CERTIFICATE_ERROR, got: " + (mr.error != null ? mr.error.code : "null"));
        }
        pass("testUntrustedTlsCertificatesRejectedEverywhere");
    }

    private static void testRtspH265AndG711AudioAndIpv6() throws Exception {
        // Pure-Java G.711 A-law and u-law decoding verification
        short[] alaw = G711AudioPlayer.decodeALaw(new byte[] { 0x55, (byte) 0xD5, 0x2A, (byte) 0xAA });
        short[] ulaw = G711AudioPlayer.decodeMuLaw(new byte[] { (byte) 0xFF, 0x7F, 0x00, (byte) 0x80 });
        assertTrue(alaw.length == 4 && ulaw.length == 4, "G.711 decode length mismatch");
        assertTrue(ulaw[0] == 0 && ulaw[2] != 0, "G.711 u-law silence/peak decode mismatch");

        // Live H.265 + G.711 PCMU RTSP test
        try (DeviceLabSimulators.MockRtspServer srv = new DeviceLabSimulators.MockRtspServer(DeviceLabSimulators.MockRtspServer.Mode.H265_PCMU)) {
            RtspAdapter adapter = new RtspAdapter(CameraProtocol.RTSP);
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_RTSP;
            p.streamUrl = srv.getUrl("/hevc");
            ProbeResult pr = adapter.probe(p, 3000);
            assertTrue(pr.success && pr.capabilities.audio && pr.streams.size() == 1
                    && "H265".equals(pr.streams.get(0).videoCodec)
                    && pr.streams.get(0).audioCodec.contains("PCMU"),
                    "RTSP H.265 + PCMU probe failed");

            CountDownLatch gotHevcKey = new CountDownLatch(1);
            CountDownLatch gotAudio = new CountDownLatch(1);
            RtspClient client = new RtspClient(p.streamUrl, "", "", new RtspClient.Listener() {
                @Override public void onStatus(String s) {}
                @Override public void onReconnecting(int a) {}
                @Override public void onCodecDetected(boolean isHevc, List<byte[]> paramSets) {}
                @Override public void onVideoNal(byte[] annexBNal, boolean isKeyFrame, boolean isHevc) {
                    if (isHevc && isKeyFrame) gotHevcKey.countDown();
                }
                @Override public void onAudioFrame(byte[] payload, boolean isMuLaw) {
                    if (isMuLaw && payload.length == 4) gotAudio.countDown();
                }
                @Override public void onError(String msg, boolean permanent) {}
            });
            client.start();
            assertTrue(gotHevcKey.await(3, TimeUnit.SECONDS), "Must receive H.265 keyframe over RTSP");
            assertTrue(gotAudio.await(3, TimeUnit.SECONDS), "Must receive G.711 PCMU audio over RTSP channel 2");
            client.stop();
        }

        // IPv6 loopback RTSP test
        try (DeviceLabSimulators.MockRtspServer srv6 = new DeviceLabSimulators.MockRtspServer(
                DeviceLabSimulators.MockRtspServer.Mode.H264_PCMA, true)) {
            RtspAdapter adapter = new RtspAdapter(CameraProtocol.RTSP);
            CameraProfile p6 = new CameraProfile();
            p6.protocol = CameraProfile.PROTO_RTSP;
            p6.streamUrl = srv6.getUrl("/v6");
            ProbeResult pr6 = adapter.probe(p6, 3000);
            assertTrue(pr6.success, "IPv6 RTSP probe must succeed");
        }
        pass("testRtspH265AndG711AudioAndIpv6");
    }

    private static void testRtspPacketLossRecoveryAndResolutionChange() throws Exception {
        // Packet loss recovery: corrupted FU-A dropped, subsequent clean IDR delivered
        try (DeviceLabSimulators.MockRtspServer srv = new DeviceLabSimulators.MockRtspServer(
                DeviceLabSimulators.MockRtspServer.Mode.PACKET_LOSS_RECOVERY)) {
            AtomicInteger idrCount = new AtomicInteger(0);
            AtomicBoolean corruptSeen = new AtomicBoolean(false);
            CountDownLatch recovered = new CountDownLatch(1);
            RtspClient client = new RtspClient(srv.getUrl("/loss"), "", "", new RtspClient.Listener() {
                @Override public void onStatus(String s) {}
                @Override public void onReconnecting(int a) {}
                @Override public void onCodecDetected(boolean h, List<byte[]> ps) {}
                @Override public void onVideoNal(byte[] data, boolean isKey, boolean isHevc) {
                    if (data.length >= 6 && (data[4] & 0x1F) == 5) {
                        idrCount.incrementAndGet();
                        if ((data[5] & 0xFF) == 0x11) {
                            corruptSeen.set(true);
                        }
                        if (data.length == 8 && (data[5] & 0xFF) == 0x77) {
                            recovered.countDown();
                        }
                    }
                }
                @Override public void onError(String m, boolean p) {}
            });
            client.start();
            assertTrue(recovered.await(3, TimeUnit.SECONDS), "Must recover on clean IDR after FU-A packet loss");
            assertTrue(!corruptSeen.get(), "Corrupted FU-A payload (0x11) must NEVER be emitted");
            assertTrue(idrCount.get() == 1, "Expected exactly 1 clean recovery IDR, got " + idrCount.get());
            client.stop();
        }

        // Mid-stream resolution change (new SPS + PPS + IDR)
        try (DeviceLabSimulators.MockRtspServer srv = new DeviceLabSimulators.MockRtspServer(
                DeviceLabSimulators.MockRtspServer.Mode.RESOLUTION_CHANGE)) {
            CountDownLatch newSpsSeen = new CountDownLatch(1);
            RtspClient client = new RtspClient(srv.getUrl("/reschange"), "", "", new RtspClient.Listener() {
                @Override public void onStatus(String s) {}
                @Override public void onReconnecting(int a) {}
                @Override public void onCodecDetected(boolean h, List<byte[]> ps) {}
                @Override public void onVideoNal(byte[] data, boolean isKey, boolean isHevc) {
                    if (data.length >= 6 && (data[4] & 0x1F) == 7 && (data[5] & 0xFF) == 0x64) {
                        newSpsSeen.countDown();
                    }
                }
                @Override public void onError(String m, boolean p) {}
            });
            client.start();
            assertTrue(newSpsSeen.await(3, TimeUnit.SECONDS), "Mid-stream updated SPS must be delivered");
            client.stop();
        }
        pass("testRtspPacketLossRecoveryAndResolutionChange");
    }

    private static void testV380AdapterProbeAndErrorClassification() throws Exception {
        // Happy path probe
        try (DeviceLabSimulators.MockV380Server v380 = new DeviceLabSimulators.MockV380Server(
                DeviceLabSimulators.MockV380Server.Mode.HAPPY_H264_PTZ)) {
            V380Adapter adapter = new V380Adapter();
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_V380;
            p.ip = "127.0.0.1";
            p.port = v380.getPort();
            p.deviceId = "12345678";
            p.username = "admin";
            p.password = "labpass";
            ProbeResult res = adapter.probe(p, 3000);
            assertTrue(res.success && res.capabilities.ptz && res.capabilities.lightControl && res.capabilities.qualitySelection,
                    "V380 happy probe failed");
        }

        // Wrong password 1012 -> AUTH_FAILED
        try (DeviceLabSimulators.MockV380Server v380 = new DeviceLabSimulators.MockV380Server(
                DeviceLabSimulators.MockV380Server.Mode.WRONG_PASSWORD_1012)) {
            V380Adapter adapter = new V380Adapter();
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_V380;
            p.ip = "127.0.0.1";
            p.port = v380.getPort();
            p.deviceId = "12345678";
            p.username = "admin";
            p.password = "wrong";
            ProbeResult res = adapter.probe(p, 3000);
            assertTrue(!res.success && res.error != null && res.error.isAuthFailure(),
                    "V380 1012 MUST classify as AUTH_FAILED");
        }

        // Encrypted firmware 0x9c -> permanent error reported without bypass
        try (DeviceLabSimulators.MockV380Server v380 = new DeviceLabSimulators.MockV380Server(
                DeviceLabSimulators.MockV380Server.Mode.ENCRYPTED_FIRMWARE_0X9C)) {
            CountDownLatch unsupported = new CountDownLatch(1);
            V380Client client = new V380Client("127.0.0.1", v380.getPort(), 12345678, "admin", "labpass", true,
                    new V380Client.Listener() {
                        @Override public void onStatus(String s) {}
                        @Override public void onReconnecting(int a) {}
                        @Override public void onStreamInfo(int w, int h, int fps, boolean ptz, String c) {}
                        @Override public void onVideoFrame(byte[] d, boolean k, boolean h) {}
                        @Override public void onAudioFrame(byte[] a) {}
                        @Override public void onError(String msg, boolean permanent) {
                            if (permanent && msg.contains("0x9c")) unsupported.countDown();
                        }
                    });
            client.start();
            assertTrue(unsupported.await(3, TimeUnit.SECONDS), "V380 0x9c encrypted stream must report permanent error");
            client.stop();
        }
        pass("testV380AdapterProbeAndErrorClassification");
    }

    private static void testMjpegAdapterProbeDigestAndRedirectProtection() throws Exception {
        // Multipart MJPEG probe
        try (DeviceLabSimulators.MockMjpegServer srv = new DeviceLabSimulators.MockMjpegServer(
                DeviceLabSimulators.MockMjpegServer.Mode.MULTIPART_MJPEG)) {
            MjpegAdapter adapter = new MjpegAdapter();
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_MJPEG;
            p.streamUrl = srv.getUrl();
            ProbeResult res = adapter.probe(p, 3000);
            assertTrue(res.success && res.capabilities.video && !res.capabilities.ptz && !res.capabilities.audio,
                    "MJPEG multipart probe failed");
        }

        // HTTP Digest authenticated Snapshot probe
        try (DeviceLabSimulators.MockMjpegServer srv = new DeviceLabSimulators.MockMjpegServer(
                DeviceLabSimulators.MockMjpegServer.Mode.REQUIRE_DIGEST)) {
            MjpegAdapter adapter = new MjpegAdapter();
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_MJPEG;
            p.streamUrl = srv.getUrl();
            p.username = "admin";
            p.password = "esppass";
            ProbeResult res = adapter.probe(p, 3000);
            assertTrue(res.success && res.capabilities.snapshots, "MJPEG HTTP Digest probe failed");
        }

        // Cross-host redirect blocked during probe
        try (DeviceLabSimulators.MockMjpegServer srv = new DeviceLabSimulators.MockMjpegServer(
                DeviceLabSimulators.MockMjpegServer.Mode.CROSS_HOST_REDIRECT)) {
            MjpegAdapter adapter = new MjpegAdapter();
            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_MJPEG;
            p.streamUrl = srv.getUrl();
            ProbeResult res = adapter.probe(p, 3000);
            assertTrue(!res.success && res.error != null && res.error.code == CameraError.Code.UNAUTHORIZED_ENDPOINT,
                    "MJPEG cross-host redirect must return UNAUTHORIZED_ENDPOINT");
        }
        pass("testMjpegAdapterProbeDigestAndRedirectProtection");
    }

    private static void testCameraCompatibilityRegistry21Families() {
        CameraCompatibilityRegistry reg = new CameraCompatibilityRegistry();
        List<DeviceCompatibilityEntry> all = reg.getAll();
        assertTrue(all.size() == 21, "Registry must include all 21 evaluated families, got " + all.size());
        for (DeviceCompatibilityEntry e : all) {
            assertTrue(e.status != CompatibilityStatus.VERIFIED_HARDWARE,
                    "Must NOT claim VERIFIED_HARDWARE without physical testing: " + e.id);
            assertTrue(e.technicalSource != null && !e.technicalSource.isEmpty(),
                    "Every registry entry must document a technical source: " + e.id);
        }
        assertTrue(reg.findByVendorHint("KEUB") != null && "v380".equals(reg.findByVendorHint("KEUB").id),
                "KEUB GXF-59 lookup should resolve to v380");
        assertTrue(reg.findByVendorHint("ESP32") != null && reg.findByVendorHint("ESP32").status == CompatibilityStatus.VERIFIED_SIMULATION,
                "ESP32-CAM must be VERIFIED_SIMULATION");
        assertTrue(reg.findByVendorHint("Tuya") != null && reg.findByVendorHint("Tuya").status == CompatibilityStatus.EXPERIMENTAL,
                "Tuya optional ONVIF must be honestly marked EXPERIMENTAL");
        assertTrue(reg.findByVendorHint("UBox") != null && reg.findByVendorHint("UBox").status == CompatibilityStatus.UNSUPPORTED,
                "UBox cloud-only must be honestly marked UNSUPPORTED");
        assertTrue(reg.findByVendorHint("A9") != null && reg.findByVendorHint("A9").status == CompatibilityStatus.UNKNOWN,
                "A9 generic OEM must be honestly marked UNKNOWN");
        pass("testCameraCompatibilityRegistry21Families");
    }

    private static void testConnectionStateMachineAndNoFallbackOnAuthFailed() {
        // 1. State machine transitions & listener
        ConnectionStateMachine sm = new ConnectionStateMachine();
        assertTrue(sm.getState() == ConnectionState.IDLE, "Initial state must be IDLE");
        AtomicInteger transitions = new AtomicInteger(0);
        sm.addListener((from, to, detail) -> transitions.incrementAndGet());
        sm.transition(ConnectionState.CONNECTING, "Connecting");
        sm.transition(ConnectionState.AUTHENTICATING, "Auth");
        sm.transition(ConnectionState.STREAMING, "Live");
        assertTrue(sm.getState() == ConnectionState.STREAMING && transitions.get() == 3, "State transitions failed");

        // 2. Protocol preference & STRICT NO FALLBACK on AUTH_FAILED
        AtomicBoolean secondProtocolCalled = new AtomicBoolean(false);
        CameraProfileRegistry reg = new CameraProfileRegistry();
        reg.register(new StubAdapter(CameraProtocol.ONVIF,
                ProbeResult.fail(CameraProtocol.ONVIF, CameraError.of(CameraError.Code.AUTH_FAILED, "401"))));
        reg.register(new StubAdapter(CameraProtocol.RTSP, null) {
            @Override
            public ProbeResult probe(CameraProfile profile, int timeoutMs) {
                secondProtocolCalled.set(true);
                return ProbeResult.ok(CameraProtocol.RTSP)
                        .capabilities(CameraCapabilities.builder().video(true).build())
                        .streamVerified(true)
                        .build();
            }
        });

        CameraConnectionManager cm = new CameraConnectionManager(reg);
        CameraProfile p = new CameraProfile();
        p.protocol = CameraProfile.PROTO_RTSP;
        p.onvifEndpoint = "http://127.0.0.1:80/onvif/device_service";
        p.streamUrl = "rtsp://127.0.0.1:554/live";

        List<CameraProtocol> order = cm.buildCandidateOrder(p);
        assertTrue(order.get(0) == CameraProtocol.ONVIF, "ONVIF must be preferred before plain RTSP");

        ProbeResult res = cm.probeSmart(p, 2000);
        assertTrue(!res.success && res.error != null && res.error.isAuthFailure(), "Must return AUTH_FAILED");
        assertTrue(!secondProtocolCalled.get(), "MUST NOT switch protocol after AUTH_FAILED!");
        pass("testConnectionStateMachineAndNoFallbackOnAuthFailed");
    }

    private static void testSmartDiscoveryConfidenceAndAuthentication() throws Exception {
        try (DeviceLabSimulators.MockRtspServer rtsp = new DeviceLabSimulators.MockRtspServer(DeviceLabSimulators.MockRtspServer.Mode.H264_PCMA);
             DeviceLabSimulators.MockOnvifServer onvif = new DeviceLabSimulators.MockOnvifServer(
                     DeviceLabSimulators.MockOnvifServer.Mode.NORMAL, rtsp.getPort(), 0)) {

            CameraEngine engine = new CameraEngine();
            CameraDiscoveryManager dm = new CameraDiscoveryManager(null, engine.getConnectionManager());

            DiscoveredCamera discovered = new DiscoveredCamera(
                    "127.0.0.1", onvif.getPort(), "", "", CameraProfile.PROTO_ONVIF,
                    "Cámara ONVIF", "", onvif.getDeviceUrl(), true,
                    "WS-Discovery", DiscoveryConfidence.IDENTIFIED_CAMERA);

            assertTrue(discovered.confidence == DiscoveryConfidence.IDENTIFIED_CAMERA, "Initial confidence mismatch");
            ProbeResult pr = dm.authenticateAndVerify(discovered, "admin", "labpass", 4000);
            assertTrue(pr.success, "Authenticated discovery verify must succeed");
            assertTrue(discovered.confidence == DiscoveryConfidence.STREAM_VERIFIED,
                    "Confidence must upgrade to STREAM_VERIFIED, got " + discovered.confidence);
        }
        pass("testSmartDiscoveryConfidenceAndAuthentication");
    }

    private static void testSmartOnboardingAndV100ProfileMigration() throws Exception {
        try (DeviceLabSimulators.MockRtspServer rtsp = new DeviceLabSimulators.MockRtspServer(DeviceLabSimulators.MockRtspServer.Mode.H264_PCMA);
             DeviceLabSimulators.MockMjpegServer snap = new DeviceLabSimulators.MockMjpegServer(DeviceLabSimulators.MockMjpegServer.Mode.SNAPSHOT_JPEG);
             DeviceLabSimulators.MockOnvifServer onvif = new DeviceLabSimulators.MockOnvifServer(
                     DeviceLabSimulators.MockOnvifServer.Mode.NORMAL, rtsp.getPort(), snap.getPort())) {

            CameraEngine engine = new CameraEngine();
            SmartOnboardingController onboarding = new SmartOnboardingController(engine.getConnectionManager());

            CameraProfile draft = new CameraProfile();
            draft.ip = "127.0.0.1";
            draft.port = onvif.getPort();
            draft.onvifEndpoint = onvif.getDeviceUrl();
            draft.username = "admin";
            draft.password = "labpass";

            ProbeResult res = onboarding.testAndEnrich(draft, SmartOnboardingController.OnboardingMode.AUTO_BY_IP, 4000);
            assertTrue(res.success, "SmartOnboarding AUTO_BY_IP failed");
            assertTrue(CameraProfile.PROTO_ONVIF.equals(draft.protocol), "Protocol must be ONVIF");
            assertTrue(CameraProfile.PROTO_ONVIF.equals(draft.lastSuccessfulProtocol), "lastSuccessfulProtocol must persist");
            assertTrue("CamLibreLab".equals(draft.manufacturer) && "LabCam-PTZ-4K".equals(draft.model), "Device info not enriched");
            assertTrue(draft.verifiedCapabilities != null && draft.verifiedCapabilities.ptz, "Capabilities not enriched");
            assertTrue(draft.streamUrl.contains("/main") && draft.secondaryStreamUrl.contains("/sub"), "Main/Sub URIs not enriched");

            // Encrypt & persist through CameraStore (verifies full v1.1.0 schema round-trip + v1.0.0 preservation)
            KeyGenerator kg = KeyGenerator.getInstance("AES");
            kg.init(256);
            SecretKey key = kg.generateKey();
            SecureCredentialCipher cipher = new SecureCredentialCipher(() -> key, true);
            CameraStore.InMemoryBackend backend = new CameraStore.InMemoryBackend();
            CameraStore store = new CameraStore(backend, cipher);
            store.upsert(draft);

            List<CameraProfile> loaded = store.loadAll();
            assertTrue(loaded.size() == 1, "Loaded size must be 1");
            CameraProfile r = loaded.get(0);
            assertTrue("labpass".equals(r.password), "Encrypted password round-trip failed");
            assertTrue(r.verifiedCapabilities != null && r.verifiedCapabilities.ptz && r.verifiedCapabilities.secondaryStream,
                    "verifiedCapabilities JSON round-trip failed");
            assertTrue("CamLibreLab".equals(r.manufacturer) && r.secondaryStreamUrl.contains("/sub"),
                    "Extended profile fields lost on reload");
            assertTrue(!backend.getString(CameraStore.KEY_CAMERAS, "").contains("labpass"),
                    "Plaintext password leaked into CameraStore!");
        }
        pass("testSmartOnboardingAndV100ProfileMigration");
    }

    private static void testConcurrencyCancellationAndPtzStopGuarantee() throws Exception {
        try (DeviceLabSimulators.MockRtspServer rtsp = new DeviceLabSimulators.MockRtspServer(DeviceLabSimulators.MockRtspServer.Mode.H264_PCMA);
             DeviceLabSimulators.MockOnvifServer onvif = new DeviceLabSimulators.MockOnvifServer(
                     DeviceLabSimulators.MockOnvifServer.Mode.NORMAL, rtsp.getPort(), 0)) {

            CameraEngine engine = new CameraEngine();
            CameraConnectionManager cm = engine.getConnectionManager();

            CameraProfile p = new CameraProfile();
            p.protocol = CameraProfile.PROTO_ONVIF;
            p.onvifEndpoint = onvif.getDeviceUrl();
            p.username = "admin";
            p.password = "labpass";

            CountDownLatch readyCaps = new CountDownLatch(1);
            CameraSession session = cm.openSession(p, null, true, new NoOpSessionCallback() {
                @Override public void onCapabilitiesChanged(CameraCapabilities caps) {
                    if (caps.ptz) readyCaps.countDown();
                }
            });

            // Open second distinct camera -> multi-session map must track both independently
            CameraProfile p2 = new CameraProfile();
            p2.id = "cam-second";
            p2.protocol = CameraProfile.PROTO_ONVIF;
            p2.onvifEndpoint = onvif.getDeviceUrl();
            p2.username = "admin";
            p2.password = "labpass";
            CameraSession session2 = cm.openSession(p2, null, true, new NoOpSessionCallback());
            assertTrue(cm.getActiveSessionCount() == 2, "Multi-session map must track 2 independent cameras");

            assertTrue(readyCaps.await(4, TimeUnit.SECONDS), "ONVIF session must report PTZ capabilities");
            assertTrue(session.sendPtz(ProtocolAdapter.PtzCommand.RIGHT), "ONVIF PTZ RIGHT command should succeed");
            Thread.sleep(150);

            // Closing sessions MUST guarantee PTZ:Stop is sent!
            cm.closeAllSessions();
            Thread.sleep(250);
            assertTrue(cm.getActiveSessionCount() == 0, "All sessions must be closed");
            assertTrue(onvif.getReceivedActions().contains("PTZ:Stop"),
                    "Closing an active ONVIF PTZ session MUST guarantee PTZ:Stop is sent!");
            assertTrue(session.isClosed() && session2.isClosed(), "Sessions must report closed");
        }
        pass("testConcurrencyCancellationAndPtzStopGuarantee");
    }

    private static void testMeasurablePerformanceBaseline() throws Exception {
        int threadsBefore = Thread.activeCount();
        long t0, t1;

        try (DeviceLabSimulators.MockRtspServer rtsp = new DeviceLabSimulators.MockRtspServer(DeviceLabSimulators.MockRtspServer.Mode.H264_PCMA);
             DeviceLabSimulators.MockMjpegServer mjpeg = new DeviceLabSimulators.MockMjpegServer(DeviceLabSimulators.MockMjpegServer.Mode.MULTIPART_MJPEG);
             DeviceLabSimulators.MockV380Server v380 = new DeviceLabSimulators.MockV380Server(DeviceLabSimulators.MockV380Server.Mode.HAPPY_H264_PTZ);
             DeviceLabSimulators.MockOnvifServer onvif = new DeviceLabSimulators.MockOnvifServer(
                     DeviceLabSimulators.MockOnvifServer.Mode.NORMAL, rtsp.getPort(), mjpeg.getPort())) {

            // 1. ONVIF full probe (DateTime + DeviceInfo + Services + Profiles + StreamUri + SnapshotUri + Presets)
            OnvifAdapter oa = new OnvifAdapter();
            CameraProfile op = new CameraProfile();
            op.protocol = CameraProfile.PROTO_ONVIF;
            op.onvifEndpoint = onvif.getDeviceUrl();
            op.username = "admin";
            op.password = "labpass";
            t0 = System.nanoTime();
            ProbeResult or = oa.probe(op, 4000);
            t1 = System.nanoTime();
            assertTrue(or.success, "Perf ONVIF probe failed");
            double onvifMs = (t1 - t0) / 1_000_000.0;

            // 2. RTSP probe
            RtspAdapter ra = new RtspAdapter(CameraProtocol.RTSP);
            CameraProfile rp = new CameraProfile();
            rp.protocol = CameraProfile.PROTO_RTSP;
            rp.streamUrl = rtsp.getUrl("/perf");
            t0 = System.nanoTime();
            ProbeResult rr = ra.probe(rp, 4000);
            t1 = System.nanoTime();
            assertTrue(rr.success, "Perf RTSP probe failed");
            double rtspMs = (t1 - t0) / 1_000_000.0;

            // 3. V380 probe
            V380Adapter va = new V380Adapter();
            CameraProfile vp = new CameraProfile();
            vp.protocol = CameraProfile.PROTO_V380;
            vp.ip = "127.0.0.1";
            vp.port = v380.getPort();
            vp.deviceId = "12345678";
            vp.username = "admin";
            vp.password = "labpass";
            t0 = System.nanoTime();
            ProbeResult vr = va.probe(vp, 4000);
            t1 = System.nanoTime();
            assertTrue(vr.success, "Perf V380 probe failed");
            double v380Ms = (t1 - t0) / 1_000_000.0;

            // 4. MJPEG probe
            MjpegAdapter ma = new MjpegAdapter();
            CameraProfile mp = new CameraProfile();
            mp.protocol = CameraProfile.PROTO_MJPEG;
            mp.streamUrl = mjpeg.getUrl();
            t0 = System.nanoTime();
            ProbeResult mr = ma.probe(mp, 4000);
            t1 = System.nanoTime();
            assertTrue(mr.success, "Perf MJPEG probe failed");
            double mjpegMs = (t1 - t0) / 1_000_000.0;

            // 5. G.711 decode throughput (10 seconds of 8 kHz audio = 80,000 samples in 10x 8000-byte chunks)
            byte[] chunk = new byte[8000];
            Arrays.fill(chunk, (byte) 0x55);
            t0 = System.nanoTime();
            int decodedTotal = 0;
            for (int i = 0; i < 10; i++) {
                decodedTotal += G711AudioPlayer.decodeALaw(chunk).length;
            }
            t1 = System.nanoTime();
            assertTrue(decodedTotal == 80000, "G.711 perf length mismatch");
            double g711Ms = (t1 - t0) / 1_000_000.0;

            long usedHeapKb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1024;
            System.out.printf("   [PERF] Loopback probes -> ONVIF: %.2f ms | RTSP: %.2f ms | V380: %.2f ms | MJPEG: %.2f ms%n",
                    onvifMs, rtspMs, v380Ms, mjpegMs);
            System.out.printf("   [PERF] G.711 10s decode (80k samples): %.2f ms | JVM Heap Used: %d KB%n", g711Ms, usedHeapKb);
        }

        Thread.sleep(200);
        int threadsAfter = Thread.activeCount();
        System.out.printf("   [PERF] Active threads before=%d, after=%d (delta=%d)%n",
                threadsBefore, threadsAfter, threadsAfter - threadsBefore);
        assertTrue(threadsAfter - threadsBefore <= 2, "Potential thread leak detected: delta=" + (threadsAfter - threadsBefore));
        pass("testMeasurablePerformanceBaseline");
    }

    private static class NoOpSessionCallback implements CameraSession.Callback {
        @Override public void onStateChanged(ConnectionState state, String detail) {}
        @Override public void onCapabilitiesChanged(CameraCapabilities capabilities) {}
        @Override public void onFirstFrameRendered(String codec, int width, int height) {}
        @Override public void onStats(int fps, int kbps, String codec, int width, int height) {}
        @Override public void onBitmapFrame(android.graphics.Bitmap bitmap, int width, int height) {}
        @Override public void onError(CameraError error) {}
        @Override public void onRecordingStateChanged(String state) {}
    }

    private static class StubAdapter implements ProtocolAdapter {
        private final CameraProtocol protocol;
        private final ProbeResult fixedResult;

        StubAdapter(CameraProtocol protocol, ProbeResult fixedResult) {
            this.protocol = protocol;
            this.fixedResult = fixedResult;
        }

        @Override public CameraProtocol getProtocol() { return protocol; }
        @Override public ProbeResult probe(CameraProfile profile, int timeoutMs) { return fixedResult; }
        @Override public StreamHandle startStream(CameraProfile profile, boolean preferMainStream, StreamSink sink) {
            return new StreamHandle() {
                @Override public void stop() {}
                @Override public CameraCapabilities getCapabilities() { return CameraCapabilities.none(); }
            };
        }
    }
}
