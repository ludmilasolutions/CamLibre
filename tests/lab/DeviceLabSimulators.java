package lab;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;

/**
 * CamLibre Device Lab & Simulator (Fase K).
 * Local, zero-cost, reproducible loopback simulators for:
 * - ONVIF Server (Device/Media/PTZ, WS-Security/Digest, XXE, untrusted XAddr, malformed XML, slow timeout)
 * - RTSP Server (H.264, H.265, G.711 A-law/u-law audio, packet loss recovery, resolution change, 401, IPv6)
 * - HTTP/MJPEG Server (multipart MJPEG, JPEG snapshot, HTTP Digest auth, cross-host redirect, oversized frame, slow)
 * - V380 Server (happy H.264+PTZ, 1012 wrong password, 0x9c encrypted firmware, EOF disconnect)
 * - Untrusted Self-Signed TLS Server (verifies ONVIF HTTPS, RTSPS, and HTTPS MJPEG reject invalid certs)
 *
 * Uses strictly synthetic fixtures — zero private footage, zero external devices.
 */
public final class DeviceLabSimulators {

    private DeviceLabSimulators() {}

    /** Minimal valid JPEG frame (synthetic 1x1 pixel SOI..EOI). */
    public static final byte[] SYNTHETIC_JPEG = new byte[] {
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 'J', 'F', 'I', 'F', 0x00,
            0x01, 0x01, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00,
            (byte) 0xFF, (byte) 0xD9
    };

    // =========================================================================
    // 1. Mock ONVIF Server
    // =========================================================================
    public static final class MockOnvifServer implements AutoCloseable {
        public enum Mode {
            NORMAL,
            REQUIRE_DIGEST,
            AUTH_401_ALWAYS,
            SOAP_NOT_AUTHORIZED,
            XXE_ATTACK,
            UNTRUSTED_XADDR,
            MALFORMED_XML,
            SLOW_TIMEOUT
        }

        private final ServerSocket server;
        private final Mode mode;
        private final int rtspPort;
        private final int snapshotPort;
        private final AtomicBoolean running = new AtomicBoolean(true);
        private final List<String> receivedActions = new CopyOnWriteArrayList<>();
        private final AtomicInteger requestCount = new AtomicInteger(0);
        private final Thread acceptThread;

        public MockOnvifServer(Mode mode, int rtspPort, int snapshotPort) throws IOException {
            this.mode = mode;
            this.rtspPort = rtspPort;
            this.snapshotPort = snapshotPort;
            this.server = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
            this.acceptThread = new Thread(this::acceptLoop, "MockOnvif-" + mode);
            this.acceptThread.setDaemon(true);
            this.acceptThread.start();
        }

        public int getPort() { return server.getLocalPort(); }
        public String getDeviceUrl() { return "http://127.0.0.1:" + getPort() + "/onvif/device_service"; }
        public List<String> getReceivedActions() { return Collections.unmodifiableList(receivedActions); }
        public int getRequestCount() { return requestCount.get(); }

        private void acceptLoop() {
            while (running.get()) {
                try {
                    Socket s = server.accept();
                    handleClient(s);
                } catch (IOException e) {
                    if (!running.get()) break;
                }
            }
        }

        private void handleClient(Socket s) {
            try (Socket sock = s) {
                sock.setSoTimeout(3000);
                InputStream in = sock.getInputStream();
                OutputStream out = sock.getOutputStream();

                StringBuilder headerBuf = new StringBuilder();
                int b;
                int contentLength = 0;
                String authHeader = "";
                while ((b = in.read()) != -1) {
                    headerBuf.append((char) b);
                    int len = headerBuf.length();
                    if (len >= 4 && headerBuf.substring(len - 4).equals("\r\n\r\n")) {
                        break;
                    }
                    if (len > 32768) break;
                }
                for (String line : headerBuf.toString().split("\r\n")) {
                    String lower = line.toLowerCase(Locale.US);
                    if (lower.startsWith("content-length:")) {
                        contentLength = Integer.parseInt(line.substring(15).trim());
                    } else if (lower.startsWith("authorization:")) {
                        authHeader = line.substring(14).trim();
                    }
                }
                byte[] bodyBytes = new byte[Math.min(contentLength, 262144)];
                int read = 0;
                while (read < bodyBytes.length) {
                    int n = in.read(bodyBytes, read, bodyBytes.length - read);
                    if (n < 0) break;
                    read += n;
                }
                String reqBody = new String(bodyBytes, 0, read, StandardCharsets.UTF_8);
                requestCount.incrementAndGet();

                if (mode == Mode.SLOW_TIMEOUT) {
                    try { Thread.sleep(4000); } catch (InterruptedException ignored) {}
                    return;
                }
                if (mode == Mode.AUTH_401_ALWAYS && !reqBody.contains("GetSystemDateAndTime")) {
                    writeHttp(out, 401, "Unauthorized",
                            "WWW-Authenticate: Digest realm=\"CamLibreLab\", nonce=\"n123\", qop=\"auth\"\r\n",
                            "Unauthorized");
                    return;
                }
                if (mode == Mode.REQUIRE_DIGEST && !reqBody.contains("GetSystemDateAndTime")) {
                    if (!authHeader.startsWith("Digest ") || !authHeader.contains("response=")) {
                        writeHttp(out, 401, "Unauthorized",
                                "WWW-Authenticate: Digest realm=\"CamLibreLab\", nonce=\"labnonce99\", qop=\"auth\"\r\n",
                                "Auth Required");
                        return;
                    }
                }
                if (mode == Mode.SOAP_NOT_AUTHORIZED && !reqBody.contains("GetSystemDateAndTime")) {
                    String fault = "<s:Envelope xmlns:s=\"http://www.w3.org/2003/05/soap-envelope\"><s:Body>"
                            + "<s:Fault><s:Code><s:Value>s:Sender</s:Value><s:Subcode><s:Value>ter:NotAuthorized</s:Value></s:Subcode></s:Code>"
                            + "<s:Reason><s:Text>NotAuthorized</s:Text></s:Reason></s:Fault></s:Body></s:Envelope>";
                    writeHttp(out, 400, "Bad Request", "", fault);
                    return;
                }
                if (mode == Mode.XXE_ATTACK) {
                    String xxe = "<?xml version=\"1.0\"?><!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>"
                            + "<s:Envelope xmlns:s=\"http://www.w3.org/2003/05/soap-envelope\"><s:Body>"
                            + "<tds:GetDeviceInformationResponse xmlns:tds=\"http://www.onvif.org/ver10/device/wsdl\">"
                            + "<tds:Manufacturer>&xxe;</tds:Manufacturer></tds:GetDeviceInformationResponse></s:Body></s:Envelope>";
                    writeHttp(out, 200, "OK", "", xxe);
                    return;
                }
                if (mode == Mode.MALFORMED_XML) {
                    writeHttp(out, 200, "OK", "", "<Envelope><Body><BrokenTag></Envelope>");
                    return;
                }

                String xml = routeSoap(reqBody);
                writeHttp(out, 200, "OK", "", xml);
            } catch (Exception ignored) {}
        }

        private String routeSoap(String req) {
            String base = "http://127.0.0.1:" + getPort();
            if (req.contains("GetSystemDateAndTime")) {
                receivedActions.add("GetSystemDateAndTime");
                return wrap("<tds:GetSystemDateAndTimeResponse xmlns:tds=\"http://www.onvif.org/ver10/device/wsdl\">"
                        + "<tds:SystemDateAndTime><tt:UTCDateTime xmlns:tt=\"http://www.onvif.org/ver10/schema\">"
                        + "<tt:Time><tt:Hour>12</tt:Hour><tt:Minute>0</tt:Minute><tt:Second>0</tt:Second></tt:Time>"
                        + "<tt:Date><tt:Year>2026</tt:Year><tt:Month>12</tt:Month><tt:Day>31</tt:Day></tt:Date>"
                        + "</tt:UTCDateTime></tds:SystemDateAndTime></tds:GetSystemDateAndTimeResponse>");
            }
            if (req.contains("GetDeviceInformation")) {
                receivedActions.add("GetDeviceInformation");
                return wrap("<tds:GetDeviceInformationResponse xmlns:tds=\"http://www.onvif.org/ver10/device/wsdl\">"
                        + "<tds:Manufacturer>CamLibreLab</tds:Manufacturer>"
                        + "<tds:Model>LabCam-PTZ-4K</tds:Model>"
                        + "<tds:FirmwareVersion>2.1.4-lab</tds:FirmwareVersion>"
                        + "<tds:SerialNumber>LAB-SN-001</tds:SerialNumber>"
                        + "<tds:HardwareId>HW-LAB-1</tds:HardwareId>"
                        + "</tds:GetDeviceInformationResponse>");
            }
            if (req.contains("GetServices")) {
                receivedActions.add("GetServices");
                String mediaXAddr = (mode == Mode.UNTRUSTED_XADDR)
                        ? "http://198.51.100.99:80/onvif/evil_media"
                        : base + "/onvif/media_service";
                return wrap("<tds:GetServicesResponse xmlns:tds=\"http://www.onvif.org/ver10/device/wsdl\">"
                        + "<tds:Service><tds:Namespace>http://www.onvif.org/ver10/media/wsdl</tds:Namespace>"
                        + "<tds:XAddr>" + mediaXAddr + "</tds:XAddr></tds:Service>"
                        + "<tds:Service><tds:Namespace>http://www.onvif.org/ver20/ptz/wsdl</tds:Namespace>"
                        + "<tds:XAddr>" + base + "/onvif/ptz_service</tds:XAddr></tds:Service>"
                        + "<tds:Service><tds:Namespace>http://www.onvif.org/ver10/events/wsdl</tds:Namespace>"
                        + "<tds:XAddr>" + base + "/onvif/events_service</tds:XAddr></tds:Service>"
                        + "</tds:GetServicesResponse>");
            }
            if (req.contains("GetCapabilities")) {
                receivedActions.add("GetCapabilities");
                return wrap("<tds:GetCapabilitiesResponse xmlns:tds=\"http://www.onvif.org/ver10/device/wsdl\">"
                        + "<tds:Capabilities><tt:Media xmlns:tt=\"http://www.onvif.org/ver10/schema\"><tt:XAddr>" + base + "/onvif/media_service</tt:XAddr></tt:Media>"
                        + "<tt:PTZ xmlns:tt=\"http://www.onvif.org/ver10/schema\"><tt:XAddr>" + base + "/onvif/ptz_service</tt:XAddr></tt:PTZ>"
                        + "</tds:Capabilities></tds:GetCapabilitiesResponse>");
            }
            if (req.contains("GetProfiles")) {
                receivedActions.add("GetProfiles");
                return wrap("<trt:GetProfilesResponse xmlns:trt=\"http://www.onvif.org/ver10/media/wsdl\" xmlns:tt=\"http://www.onvif.org/ver10/schema\">"
                        + "<trt:Profiles token=\"prof_main\"><tt:Name>MainStream</tt:Name>"
                        + "<tt:VideoEncoderConfiguration><tt:Encoding>H264</tt:Encoding>"
                        + "<tt:Resolution><tt:Width>1920</tt:Width><tt:Height>1080</tt:Height></tt:Resolution>"
                        + "<tt:RateControl><tt:FrameRateLimit>25</tt:FrameRateLimit><tt:BitrateLimit>2048</tt:BitrateLimit></tt:RateControl>"
                        + "</tt:VideoEncoderConfiguration>"
                        + "<tt:AudioEncoderConfiguration><tt:Encoding>G711</tt:Encoding></tt:AudioEncoderConfiguration>"
                        + "</trt:Profiles>"
                        + "<trt:Profiles token=\"prof_sub\"><tt:Name>SubStream</tt:Name>"
                        + "<tt:VideoEncoderConfiguration><tt:Encoding>H265</tt:Encoding>"
                        + "<tt:Resolution><tt:Width>640</tt:Width><tt:Height>360</tt:Height></tt:Resolution>"
                        + "<tt:RateControl><tt:FrameRateLimit>15</tt:FrameRateLimit><tt:BitrateLimit>512</tt:BitrateLimit></tt:RateControl>"
                        + "</tt:VideoEncoderConfiguration>"
                        + "</trt:Profiles></trt:GetProfilesResponse>");
            }
            if (req.contains("GetStreamUri")) {
                receivedActions.add("GetStreamUri");
                String path = req.contains("prof_sub") ? "/sub" : "/main";
                String uri = "rtsp://127.0.0.1:" + rtspPort + path;
                return wrap("<trt:GetStreamUriResponse xmlns:trt=\"http://www.onvif.org/ver10/media/wsdl\" xmlns:tt=\"http://www.onvif.org/ver10/schema\">"
                        + "<trt:MediaUri><tt:Uri>" + uri + "</tt:Uri></trt:MediaUri></trt:GetStreamUriResponse>");
            }
            if (req.contains("GetSnapshotUri")) {
                receivedActions.add("GetSnapshotUri");
                String uri = "http://127.0.0.1:" + snapshotPort + "/snapshot.jpg";
                return wrap("<trt:GetSnapshotUriResponse xmlns:trt=\"http://www.onvif.org/ver10/media/wsdl\" xmlns:tt=\"http://www.onvif.org/ver10/schema\">"
                        + "<trt:MediaUri><tt:Uri>" + uri + "</tt:Uri></trt:MediaUri></trt:GetSnapshotUriResponse>");
            }
            if (req.contains("GetStatus")) {
                receivedActions.add("PTZ:GetStatus");
                return wrap("<tptz:GetStatusResponse xmlns:tptz=\"http://www.onvif.org/ver20/ptz/wsdl\" xmlns:tt=\"http://www.onvif.org/ver10/schema\">"
                        + "<tptz:PTZStatus><tt:Position><tt:PanTilt x=\"0.25\" y=\"-0.10\"/><tt:Zoom x=\"0.50\"/></tt:Position>"
                        + "<tt:MoveStatus><tt:PanTilt>IDLE</tt:PanTilt></tt:MoveStatus></tptz:PTZStatus></tptz:GetStatusResponse>");
            }
            if (req.contains("ContinuousMove")) {
                receivedActions.add("PTZ:ContinuousMove");
                return wrap("<tptz:ContinuousMoveResponse xmlns:tptz=\"http://www.onvif.org/ver20/ptz/wsdl\"/>");
            }
            if (req.contains("RelativeMove")) {
                receivedActions.add("PTZ:RelativeMove");
                return wrap("<tptz:RelativeMoveResponse xmlns:tptz=\"http://www.onvif.org/ver20/ptz/wsdl\"/>");
            }
            if (req.contains("AbsoluteMove")) {
                receivedActions.add("PTZ:AbsoluteMove");
                return wrap("<tptz:AbsoluteMoveResponse xmlns:tptz=\"http://www.onvif.org/ver20/ptz/wsdl\"/>");
            }
            if (req.contains(":Stop") || req.contains("<Stop")) {
                receivedActions.add("PTZ:Stop");
                return wrap("<tptz:StopResponse xmlns:tptz=\"http://www.onvif.org/ver20/ptz/wsdl\"/>");
            }
            if (req.contains("GetPresets")) {
                receivedActions.add("PTZ:GetPresets");
                return wrap("<tptz:GetPresetsResponse xmlns:tptz=\"http://www.onvif.org/ver20/ptz/wsdl\" xmlns:tt=\"http://www.onvif.org/ver10/schema\">"
                        + "<tptz:Preset token=\"p1\"><tt:Name>Entrada</tt:Name></tptz:Preset>"
                        + "<tptz:Preset token=\"p2\"><tt:Name>Patio</tt:Name></tptz:Preset>"
                        + "</tptz:GetPresetsResponse>");
            }
            if (req.contains("GotoPreset")) {
                receivedActions.add("PTZ:GotoPreset");
                return wrap("<tptz:GotoPresetResponse xmlns:tptz=\"http://www.onvif.org/ver20/ptz/wsdl\"/>");
            }
            return wrap("<ok/>");
        }

        private static String wrap(String inner) {
            return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<s:Envelope xmlns:s=\"http://www.w3.org/2003/05/soap-envelope\"><s:Body>"
                    + inner + "</s:Body></s:Envelope>";
        }

        private static void writeHttp(OutputStream out, int code, String reason, String extraHeaders, String body) throws IOException {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            String hdr = "HTTP/1.1 " + code + " " + reason + "\r\n"
                    + "Content-Type: application/soap+xml; charset=utf-8\r\n"
                    + extraHeaders
                    + "Content-Length: " + b.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(hdr.getBytes(StandardCharsets.US_ASCII));
            out.write(b);
            out.flush();
        }

        @Override
        public void close() {
            running.set(false);
            try { server.close(); } catch (IOException ignored) {}
            try { acceptThread.join(500); } catch (InterruptedException ignored) {}
        }
    }

    // =========================================================================
    // 2. Mock RTSP Server (H.264, H.265, G.711 A-law/u-law, Packet Loss, IPv6)
    // =========================================================================
    public static final class MockRtspServer implements AutoCloseable {
        public enum Mode {
            H264_PCMA,
            H265_PCMU,
            PACKET_LOSS_RECOVERY,
            RESOLUTION_CHANGE,
            AUTH_401
        }

        private final ServerSocket server;
        private final Mode mode;
        private final boolean ipv6;
        private final AtomicBoolean running = new AtomicBoolean(true);
        private final Thread acceptThread;

        public MockRtspServer(Mode mode) throws IOException {
            this(mode, false);
        }

        public MockRtspServer(Mode mode, boolean ipv6) throws IOException {
            this.mode = mode;
            this.ipv6 = ipv6;
            InetAddress bindAddr = ipv6 ? InetAddress.getByName("::1") : InetAddress.getByName("127.0.0.1");
            this.server = new ServerSocket(0, 16, bindAddr);
            this.acceptThread = new Thread(this::acceptLoop, "MockRtsp-" + mode);
            this.acceptThread.setDaemon(true);
            this.acceptThread.start();
        }

        public int getPort() { return server.getLocalPort(); }

        public String getUrl(String path) {
            return "rtsp://" + (ipv6 ? "[::1]" : "127.0.0.1") + ":" + getPort() + path;
        }

        private void acceptLoop() {
            while (running.get()) {
                try {
                    Socket s = server.accept();
                    handleClient(s);
                } catch (IOException e) {
                    if (!running.get()) break;
                }
            }
        }

        private static byte[] rtp(int pt, int seq, int ts, byte[] payload) {
            byte[] p = new byte[12 + payload.length];
            p[0] = (byte) 0x80;
            p[1] = (byte) (pt & 0x7F);
            p[2] = (byte) ((seq >> 8) & 0xFF);
            p[3] = (byte) (seq & 0xFF);
            p[4] = (byte) ((ts >> 24) & 0xFF);
            p[5] = (byte) ((ts >> 16) & 0xFF);
            p[6] = (byte) ((ts >> 8) & 0xFF);
            p[7] = (byte) (ts & 0xFF);
            System.arraycopy(payload, 0, p, 12, payload.length);
            return p;
        }

        private static void writeInterleaved(OutputStream out, int ch, byte[] rtp) throws IOException {
            out.write(new byte[] { '$', (byte) ch, (byte) ((rtp.length >> 8) & 0xFF), (byte) (rtp.length & 0xFF) });
            out.write(rtp);
        }

        private void handleClient(Socket sock) {
            try (Socket s = sock) {
                s.setSoTimeout(3000);
                BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                OutputStream out = s.getOutputStream();

                String sdp;
                if (mode == Mode.H265_PCMU) {
                    String vps = Base64.getEncoder().encodeToString(new byte[] { 0x40, 0x01, 0x0c, 0x01 });
                    String sps = Base64.getEncoder().encodeToString(new byte[] { 0x42, 0x01, 0x01, 0x01 });
                    String pps = Base64.getEncoder().encodeToString(new byte[] { 0x44, 0x01, (byte) 0xc1, 0x72 });
                    sdp = "v=0\r\nm=video 0 RTP/AVP 96\r\na=rtpmap:96 H265/90000\r\n"
                            + "a=fmtp:96 sprop-vps=" + vps + ";sprop-sps=" + sps + ";sprop-pps=" + pps + "\r\n"
                            + "a=control:trackID=0\r\n"
                            + "m=audio 0 RTP/AVP 0\r\na=rtpmap:0 PCMU/8000\r\na=control:trackID=1\r\n";
                } else {
                    String sps = Base64.getEncoder().encodeToString(new byte[] { 0x67, 0x42, 0x00, 0x1e });
                    String pps = Base64.getEncoder().encodeToString(new byte[] { 0x68, (byte) 0xce, 0x38, (byte) 0x80 });
                    sdp = "v=0\r\nm=video 0 RTP/AVP 96\r\na=rtpmap:96 H264/90000\r\n"
                            + "a=fmtp:96 packetization-mode=1;sprop-parameter-sets=" + sps + "," + pps + "\r\n"
                            + "a=control:trackID=0\r\n"
                            + "m=audio 0 RTP/AVP 8\r\na=rtpmap:8 PCMA/8000\r\na=control:trackID=1\r\n";
                }

                int setupCount = 0;
                while (running.get()) {
                    String reqLine = br.readLine();
                    if (reqLine == null) break;
                    String cseq = "1";
                    String line;
                    while ((line = br.readLine()) != null && !line.isEmpty()) {
                        if (line.toLowerCase(Locale.US).startsWith("cseq:")) {
                            cseq = line.substring(5).trim();
                        }
                    }

                    if (reqLine.startsWith("OPTIONS")) {
                        out.write(("RTSP/1.0 200 OK\r\nCSeq: " + cseq + "\r\nPublic: OPTIONS, DESCRIBE, SETUP, PLAY, TEARDOWN\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    } else if (mode == Mode.AUTH_401) {
                        out.write(("RTSP/1.0 401 Unauthorized\r\nCSeq: " + cseq + "\r\nWWW-Authenticate: Digest realm=\"LabRTSP\", nonce=\"abc\"\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    } else if (reqLine.startsWith("DESCRIBE")) {
                        out.write(("RTSP/1.0 200 OK\r\nCSeq: " + cseq + "\r\nContent-Type: application/sdp\r\nContent-Length: " + sdp.length() + "\r\n\r\n" + sdp).getBytes(StandardCharsets.US_ASCII));
                    } else if (reqLine.startsWith("SETUP")) {
                        String interleaved = (setupCount == 0) ? "0-1" : "2-3";
                        setupCount++;
                        out.write(("RTSP/1.0 200 OK\r\nCSeq: " + cseq + "\r\nSession: LABSESS1;timeout=30\r\nTransport: RTP/AVP/TCP;unicast;interleaved=" + interleaved + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    } else if (reqLine.startsWith("PLAY")) {
                        out.write(("RTSP/1.0 200 OK\r\nCSeq: " + cseq + "\r\nSession: LABSESS1\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                        if (mode == Mode.H265_PCMU) {
                            // H.265 IDR_W_RADL NAL (type 19 -> header byte0 = 19<<1 = 0x26, byte1 = 0x01)
                            writeInterleaved(out, 0, rtp(96, 1, 90000, new byte[] { 0x26, 0x01, 0x11, 0x22, 0x33 }));
                            writeInterleaved(out, 2, rtp(0, 1, 8000, new byte[] { 0x55, (byte) 0xAA, 0x33, 0x44 }));
                        } else if (mode == Mode.PACKET_LOSS_RECOVERY) {
                            // Corrupted FU-A with missing seq 2, followed by clean recovery IDR seq 4
                            writeInterleaved(out, 0, rtp(96, 1, 90000, new byte[] { 0x7C, (byte) 0x85, 0x11, 0x22 }));
                            writeInterleaved(out, 0, rtp(96, 3, 90000, new byte[] { 0x7C, 0x45, 0x33, 0x44 }));
                            writeInterleaved(out, 0, rtp(96, 4, 93600, new byte[] { 0x65, 0x77, (byte) 0x88, (byte) 0x99 }));
                        } else if (mode == Mode.RESOLUTION_CHANGE) {
                            writeInterleaved(out, 0, rtp(96, 1, 90000, new byte[] { 0x65, 0x01, 0x02 }));
                            writeInterleaved(out, 0, rtp(96, 2, 93600, new byte[] { 0x67, 0x64, 0x00, 0x28 })); // new SPS
                            writeInterleaved(out, 0, rtp(96, 3, 93600, new byte[] { 0x68, (byte) 0xee, 0x3c, (byte) 0x80 })); // new PPS
                            writeInterleaved(out, 0, rtp(96, 4, 97200, new byte[] { 0x65, 0x03, 0x04 }));
                        } else {
                            writeInterleaved(out, 0, rtp(96, 1, 90000, new byte[] { 0x65, 0x11, 0x22, 0x33 }));
                            writeInterleaved(out, 2, rtp(8, 1, 8000, new byte[] { 0x2A, 0x55, (byte) 0xD5, 0x10 }));
                        }
                        out.flush();
                        Thread.sleep(250);
                        break;
                    } else if (reqLine.startsWith("TEARDOWN")) {
                        out.write(("RTSP/1.0 200 OK\r\nCSeq: " + cseq + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                        break;
                    }
                    out.flush();
                }
            } catch (Exception ignored) {}
        }

        @Override
        public void close() {
            running.set(false);
            try { server.close(); } catch (IOException ignored) {}
            try { acceptThread.join(500); } catch (InterruptedException ignored) {}
        }
    }

    // =========================================================================
    // 3. Mock HTTP/MJPEG & Snapshot Server
    // =========================================================================
    public static final class MockMjpegServer implements AutoCloseable {
        public enum Mode {
            MULTIPART_MJPEG,
            SNAPSHOT_JPEG,
            REQUIRE_DIGEST,
            CROSS_HOST_REDIRECT,
            AUTH_401
        }

        private final ServerSocket server;
        private final Mode mode;
        private final AtomicBoolean running = new AtomicBoolean(true);
        private final Thread acceptThread;

        public MockMjpegServer(Mode mode) throws IOException {
            this.mode = mode;
            this.server = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
            this.acceptThread = new Thread(this::acceptLoop, "MockMjpeg-" + mode);
            this.acceptThread.setDaemon(true);
            this.acceptThread.start();
        }

        public int getPort() { return server.getLocalPort(); }
        public String getUrl() {
            String path = (mode == Mode.SNAPSHOT_JPEG) ? "/snapshot.jpg" : "/mjpeg";
            return "http://127.0.0.1:" + getPort() + path;
        }

        private void acceptLoop() {
            while (running.get()) {
                try {
                    Socket s = server.accept();
                    handleClient(s);
                } catch (IOException e) {
                    if (!running.get()) break;
                }
            }
        }

        private void handleClient(Socket sock) {
            try (Socket s = sock) {
                s.setSoTimeout(3000);
                BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                OutputStream out = s.getOutputStream();
                String line;
                String auth = "";
                while ((line = br.readLine()) != null && !line.isEmpty()) {
                    if (line.toLowerCase(Locale.US).startsWith("authorization:")) {
                        auth = line.substring(14).trim();
                    }
                }

                if (mode == Mode.AUTH_401) {
                    out.write("HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Basic realm=\"Cam\"\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                } else if (mode == Mode.REQUIRE_DIGEST && !auth.startsWith("Digest ")) {
                    out.write("HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Digest realm=\"EspCam\", nonce=\"espnonce\", qop=\"auth\"\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                } else if (mode == Mode.CROSS_HOST_REDIRECT) {
                    out.write("HTTP/1.1 302 Found\r\nLocation: http://evil.example.net/steal\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                } else if (mode == Mode.SNAPSHOT_JPEG || mode == Mode.REQUIRE_DIGEST) {
                    String hdr = "HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nContent-Length: " + SYNTHETIC_JPEG.length + "\r\nConnection: close\r\n\r\n";
                    out.write(hdr.getBytes(StandardCharsets.US_ASCII));
                    out.write(SYNTHETIC_JPEG);
                } else {
                    String hdr = "HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=frame\r\n\r\n";
                    out.write(hdr.getBytes(StandardCharsets.US_ASCII));
                    for (int i = 0; i < 3; i++) {
                        String part = "--frame\r\nContent-Type: image/jpeg\r\nContent-Length: " + SYNTHETIC_JPEG.length + "\r\n\r\n";
                        out.write(part.getBytes(StandardCharsets.US_ASCII));
                        out.write(SYNTHETIC_JPEG);
                        out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                        Thread.sleep(30);
                    }
                }
                out.flush();
            } catch (Exception ignored) {}
        }

        @Override
        public void close() {
            running.set(false);
            try { server.close(); } catch (IOException ignored) {}
            try { acceptThread.join(500); } catch (InterruptedException ignored) {}
        }
    }

    // =========================================================================
    // 4. Mock V380 Server
    // =========================================================================
    public static final class MockV380Server implements AutoCloseable {
        public enum Mode {
            HAPPY_H264_PTZ,
            WRONG_PASSWORD_1012,
            ENCRYPTED_FIRMWARE_0X9C
        }

        private final ServerSocket server;
        private final Mode mode;
        private final AtomicBoolean running = new AtomicBoolean(true);
        private final Thread acceptThread;

        public MockV380Server(Mode mode) throws IOException {
            this.mode = mode;
            this.server = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
            this.acceptThread = new Thread(this::acceptLoop, "MockV380-" + mode);
            this.acceptThread.setDaemon(true);
            this.acceptThread.start();
        }

        public int getPort() { return server.getLocalPort(); }

        private void acceptLoop() {
            while (running.get()) {
                try (Socket s = server.accept()) {
                    s.setSoTimeout(3000);
                    InputStream in = s.getInputStream();
                    OutputStream out = s.getOutputStream();
                    byte[] req = new byte[520];
                    int n = in.read(req);
                    if (n < 4) continue;
                    int cmd = ByteBuffer.wrap(req).order(ByteOrder.LITTLE_ENDIAN).getInt(0);
                    if (cmd == 1167) {
                        byte[] resp = new byte[256];
                        ByteBuffer bb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
                        bb.putInt(0, 1168);
                        if (mode == Mode.WRONG_PASSWORD_1012) {
                            bb.putInt(4, 1012);
                        } else {
                            bb.putInt(4, 1001);
                            resp[12] = 2;
                            bb.putInt(13, 0x11223344);
                            resp[67] = 1; // hasPtz
                        }
                        out.write(resp);
                        out.flush();
                    } else if (cmd == 301) {
                        byte[] resp401 = new byte[32];
                        ByteBuffer rb = ByteBuffer.wrap(resp401).order(ByteOrder.LITTLE_ENDIAN);
                        rb.putInt(0, 401);
                        rb.putInt(4, 402);
                        rb.putShort(8, (short) 20);
                        rb.putInt(10, 1280);
                        rb.putInt(14, 720);
                        out.write(resp401);
                        out.flush();

                        // Wait for 303 start
                        in.read(req);
                        if (mode == Mode.ENCRYPTED_FIRMWARE_0X9C) {
                            byte[] encHdr = new byte[12];
                            encHdr[0] = (byte) 0x9c;
                            out.write(encHdr);
                            out.flush();
                        } else {
                            byte[] payload = { 0, 0, 0, 1, 0x67, 0x42, 0x00, 0x1e, 0, 0, 0, 1, 0x68, (byte) 0xce, 0x38, (byte) 0x80 };
                            byte[] hdr = new byte[12];
                            hdr[0] = 0x7f;
                            hdr[1] = 0x00;
                            hdr[3] = 1;
                            hdr[7] = (byte) payload.length;
                            out.write(hdr);
                            out.write(payload);
                            out.flush();
                            Thread.sleep(250);
                        }
                    }
                } catch (Exception e) {
                    if (!running.get()) break;
                }
            }
        }

        @Override
        public void close() {
            running.set(false);
            try { server.close(); } catch (IOException ignored) {}
            try { acceptThread.join(500); } catch (InterruptedException ignored) {}
        }
    }

    // =========================================================================
    // 5. Ephemeral Self-Signed TLS Server (tests strict cert rejection!)
    // =========================================================================
    public static final class MockUntrustedTlsServer implements AutoCloseable {
        private final File ksFile;
        private final SSLServerSocket server;
        private final AtomicBoolean running = new AtomicBoolean(true);
        private final Thread acceptThread;

        public MockUntrustedTlsServer() throws Exception {
            ksFile = File.createTempFile("camlibre_lab_tls_", ".p12");
            ksFile.delete();
            String ephemeralPass = "ephemeralLab" + System.nanoTime();

            Process p = new ProcessBuilder(
                    "keytool", "-genkeypair",
                    "-storetype", "PKCS12",
                    "-keystore", ksFile.getAbsolutePath(),
                    "-storepass", ephemeralPass,
                    "-keypass", ephemeralPass,
                    "-alias", "labtls",
                    "-keyalg", "RSA",
                    "-keysize", "2048",
                    "-validity", "1",
                    "-dname", "CN=127.0.0.1, O=CamLibreLab"
            ).redirectErrorStream(true).start();
            int exit = p.waitFor();
            if (exit != 0) {
                throw new IOException("keytool failed generating ephemeral lab cert: " + exit);
            }

            KeyStore ks = KeyStore.getInstance("PKCS12");
            try (FileInputStream fis = new FileInputStream(ksFile)) {
                ks.load(fis, ephemeralPass.toCharArray());
            }
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(ks, ephemeralPass.toCharArray());
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(kmf.getKeyManagers(), null, null);
            SSLServerSocketFactory ssf = ctx.getServerSocketFactory();
            server = (SSLServerSocket) ssf.createServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));

            acceptThread = new Thread(() -> {
                while (running.get()) {
                    try (Socket s = server.accept()) {
                        s.setSoTimeout(2000);
                        s.getInputStream().read();
                    } catch (Exception ignored) {
                        if (!running.get()) break;
                    }
                }
            }, "MockUntrustedTls");
            acceptThread.setDaemon(true);
            acceptThread.start();
        }

        public int getPort() { return server.getLocalPort(); }

        @Override
        public void close() {
            running.set(false);
            try { server.close(); } catch (IOException ignored) {}
            try { acceptThread.join(500); } catch (InterruptedException ignored) {}
            if (ksFile != null && ksFile.exists()) {
                ksFile.delete();
            }
        }
    }
}
