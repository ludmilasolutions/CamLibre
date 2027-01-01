import com.camlibre.app.discovery.NetworkScanner;
import com.camlibre.app.media.HardwareVideoDecoder;
import com.camlibre.app.model.DiscoveredCamera;
import com.camlibre.app.protocol.RtspClient;
import com.camlibre.app.protocol.V380Auth;
import com.camlibre.app.protocol.V380Client;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

public class ProtocolUnitTests {

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    private static byte[] aesDecrypt(byte[] data, byte[] key16) throws Exception {
        Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key16, "AES"));
        return c.doFinal(data);
    }

    public static void main(String[] args) throws Exception {
        testV380AuthRoundTrip();
        testV380Packets();
        testV380CodecDetection();
        testRtspSdpAndDigest();
        testV380DiscoveryParser();
        testAnnexBSplitter();
        System.out.println("ALL 6 PROTOCOL TEST SUITES PASSED!");
    }

    private static void testV380AuthRoundTrip() throws Exception {
        String pwd = "MiClave2026";
        byte[] encClassic = V380Auth.encryptPasswordClassic(pwd);
        assertTrue(encClassic.length == 32, "Classic encrypted password must be 32 bytes");

        byte[] randKey = Arrays.copyOfRange(encClassic, 0, 16);
        byte[] cipherBlock = Arrays.copyOfRange(encClassic, 16, 32);

        // Reverse pass 2 (randomKey), then pass 1 (static macrovideo key)
        byte[] afterPass2 = aesDecrypt(cipherBlock, randKey);
        byte[] plain = aesDecrypt(afterPass2, "macrovideo+*#!^@".getBytes(StandardCharsets.US_ASCII));
        String recovered = new String(plain, StandardCharsets.UTF_8).replace("\0", "");
        assertTrue(pwd.equals(recovered), "Double AES decrypt mismatch: got '" + recovered + "'");

        byte[] encExt = V380Auth.encryptPasswordExtended(pwd);
        assertTrue(encExt.length == 64, "Extended v31 encrypted password must be 64 bytes");
        System.out.println("[OK] testV380AuthRoundTrip");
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
        System.out.println("[OK] testV380Packets");
    }

    private static void testV380CodecDetection() {
        byte[] h264Sps = { 0, 0, 0, 1, 0x67, 0x42, 0x00, 0x1f };
        byte[] h265Vps = { 0, 0, 0, 1, 0x40, 0x01, 0x0c, 0x01 };
        byte[] encryptedGarbage = { 0x19, (byte)0x8a, 0x77, (byte)0xf3, 0x44, (byte)0x91, 0x22, 0x10 };

        assertTrue(V380Client.findAnnexBStart(h264Sps) == 0, "Should find H.264 start code");
        assertTrue(!V380Client.detectHevc(h264Sps), "H.264 SPS must not be detected as HEVC");
        assertTrue(V380Client.detectHevc(h265Vps), "H.265 VPS must be detected as HEVC");
        assertTrue(V380Client.findAnnexBStart(encryptedGarbage) == -1, "Random bytes must not match Annex-B");
        System.out.println("[OK] testV380CodecDetection");
    }

    private static void testRtspSdpAndDigest() throws Exception {
        String spsB64 = Base64.getEncoder().encodeToString(new byte[]{ 0x67, 0x42, 0x00, 0x1e });
        String ppsB64 = Base64.getEncoder().encodeToString(new byte[]{ 0x68, (byte)0xce, 0x38, (byte)0x80 });
        String sdp = "v=0\r\n" +
                "m=video 0 RTP/AVP 96\r\n" +
                "a=rtpmap:96 H264/90000\r\n" +
                "a=fmtp:96 packetization-mode=1;sprop-parameter-sets=" + spsB64 + "," + ppsB64 + "\r\n" +
                "a=control:track1\r\n";

        RtspClient.SdpVideoTrack track = RtspClient.parseSdpVideoTrack(sdp, "rtsp://192.168.1.50:554/live/ch00_0");
        assertTrue(track != null, "SDP video track must parse");
        assertTrue(!track.isHevc, "Track must be H.264");
        assertTrue("rtsp://192.168.1.50:554/live/ch00_0/track1".equals(track.controlUrl), "Control URL mismatch: " + track.controlUrl);
        assertTrue(track.paramSets.size() == 2, "Must extract 2 param sets (SPS+PPS)");

        String digest = RtspClient.buildDigestHeader("DESCRIBE", "rtsp://192.168.1.50:554/live/ch00_0",
                "admin", "1234", "IPCam", "abcdef123456");
        assertTrue(digest.startsWith("Digest username=\"admin\"") && digest.contains("response=\""), "Invalid digest header");
        System.out.println("[OK] testRtspSdpAndDigest");
    }

    private static void testV380DiscoveryParser() {
        String sample = "NVDEVSEARCH^100^192.168.1.88^255.255.255.0^192.168.1.1^8800^54321987^aa:bb:cc:11:22:33^V380";
        DiscoveredCamera cam = NetworkScanner.parseV380DiscoveryPayload(sample, "192.168.1.88");
        assertTrue(cam != null, "Must parse V380 discovery response");
        assertTrue("192.168.1.88".equals(cam.ip), "IP mismatch");
        assertTrue("54321987".equals(cam.deviceId), "Device ID mismatch: " + cam.deviceId);
        assertTrue("aa:bb:cc:11:22:33".equals(cam.mac), "MAC mismatch: " + cam.mac);
        System.out.println("[OK] testV380DiscoveryParser");
    }

    private static void testAnnexBSplitter() {
        byte[] stream = {
                0, 0, 0, 1, 0x67, 0x42, 0x1e,
                0, 0, 1, 0x68, (byte)0xce,
                0, 0, 0, 1, 0x65, 0x11, 0x22, 0x33
        };
        List<byte[]> nals = HardwareVideoDecoder.splitAnnexBNals(stream);
        assertTrue(nals.size() == 3, "Expected 3 NAL units, got " + nals.size());
        assertTrue(nals.get(0).length == 7, "NAL 0 length mismatch");
        assertTrue(nals.get(1).length == 5, "NAL 1 length mismatch");
        assertTrue(nals.get(2).length == 8, "NAL 2 length mismatch");
        System.out.println("[OK] testAnnexBSplitter");
    }
}
