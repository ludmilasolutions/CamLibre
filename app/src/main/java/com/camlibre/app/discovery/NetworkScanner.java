package com.camlibre.app.discovery;

import android.content.Context;
import android.net.wifi.WifiManager;

import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.model.DiscoveredCamera;
import com.camlibre.app.security.UrlSanitizer;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 3-in-1 Local LAN Camera Discovery Engine.
 *
 * Hardened in v1.0.1:
 * - Strictly limited to active RFC 1918 private LAN interfaces.
 * - Computes real host range from actual InterfaceAddress network prefix length (capped at 510 hosts).
 * - Clearly distinguishes protocol-verified cameras (V380 UDP / ONVIF WS-Discovery) from
 *   unverified open-port detections; never claims an unverified RTSP path is confirmed.
 * - Deterministic cancellation of executors and sockets.
 * - Never performs automatic password attempts.
 */
public class NetworkScanner {

    public interface Callback {
        void onCameraFound(DiscoveredCamera camera);
        void onProgress(String message);
        void onFinished(int totalFound);
    }

    public static final int MAX_SUBNET_HOSTS = 510; // clamp huge /16 subnets cleanly

    private static final Pattern IPV4_PATTERN = Pattern.compile("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b");
    private static final Pattern MAC_PATTERN = Pattern.compile("\\b(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}\\b");
    private static final Pattern DEVID_PATTERN = Pattern.compile("\\b(\\d{7,10})\\b");
    private static final Pattern XADDRS_PATTERN = Pattern.compile("<[^>]*XAddrs[^>]*>([^<]+)<", Pattern.CASE_INSENSITIVE);

    private final Context context;
    private volatile boolean cancelled = false;
    private volatile ExecutorService mainPool;
    private volatile ExecutorService probePool;
    private volatile DatagramSocket activeV380ListenSock;
    private volatile DatagramSocket activeOnvifSock;

    public NetworkScanner(Context context) {
        this.context = context != null ? context.getApplicationContext() : null;
    }

    public void cancel() {
        cancelled = true;
        closeQuietly(activeV380ListenSock);
        closeQuietly(activeOnvifSock);
        if (probePool != null) probePool.shutdownNow();
        if (mainPool != null) mainPool.shutdownNow();
    }

    public void scanAsync(Callback callback) {
        new Thread(() -> runScan(callback), "CamLibre-Scanner").start();
    }

    private void runScan(Callback callback) {
        WifiManager.MulticastLock multicastLock = null;
        Map<String, DiscoveredCamera> foundMap = new ConcurrentHashMap<>();
        try {
            LanInterface lan = findActivePrivateLan();
            if (lan == null) {
                callback.onProgress("Sin red Wi-Fi/LAN privada activa (RFC 1918). Conectate al Wi-Fi de tu cámara.");
                callback.onFinished(0);
                return;
            }

            if (context != null) {
                WifiManager wm = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    multicastLock = wm.createMulticastLock("CamLibreDiscovery");
                    multicastLock.setReferenceCounted(true);
                    multicastLock.acquire();
                }
            }

            mainPool = Executors.newFixedThreadPool(3);
            callback.onProgress("Escaneando red local " + lan.localIp + "/" + lan.prefixLength + " (V380, ONVIF, puertos LAN)...");

            mainPool.submit(() -> discoverV380Udp(lan, foundMap, callback));
            mainPool.submit(() -> discoverOnvifWs(foundMap, callback));
            mainPool.submit(() -> probeLocalSubnet(lan, foundMap, callback));

            mainPool.shutdown();
            mainPool.awaitTermination(8, TimeUnit.SECONDS);
            if (!mainPool.isTerminated()) {
                mainPool.shutdownNow();
            }
        } catch (Exception ignored) {
        } finally {
            if (probePool != null) probePool.shutdownNow();
            if (multicastLock != null && multicastLock.isHeld()) {
                try { multicastLock.release(); } catch (Exception ignored) {}
            }
            callback.onFinished(foundMap.size());
        }
    }

    private void emitOrUpgrade(Map<String, DiscoveredCamera> foundMap, DiscoveredCamera cam, Callback callback) {
        if (cam == null || cam.ip == null || cam.ip.isEmpty() || cancelled) return;
        if (!UrlSanitizer.isPrivateLanHost(cam.ip)) return;

        String key = cam.getUniqueKey();
        DiscoveredCamera existing = foundMap.get(key);
        if (existing == null) {
            if (foundMap.putIfAbsent(key, cam) == null) {
                callback.onCameraFound(cam);
            }
        } else if (!existing.verified && cam.verified) {
            // Upgrade unverified port detection to protocol-verified camera
            foundMap.put(key, cam);
            callback.onCameraFound(cam);
        }
    }

    private void discoverV380Udp(LanInterface lan, Map<String, DiscoveredCamera> foundMap, Callback callback) {
        DatagramSocket listenSock = null;
        DatagramSocket sendSock = null;
        try {
            listenSock = new DatagramSocket(null);
            listenSock.setReuseAddress(true);
            listenSock.bind(new InetSocketAddress(10009));
            listenSock.setSoTimeout(400);
            activeV380ListenSock = listenSock;

            sendSock = new DatagramSocket();
            sendSock.setBroadcast(true);

            byte[] devSearch = buildPaddedAscii("NVDEVSEARCH^100", 128);
            byte[] grpSearch = buildPaddedAscii("NVGROUPSEARCH^100^0", 128);
            InetAddress bcast = InetAddress.getByName(lan.broadcastIp != null ? lan.broadcastIp : "255.255.255.255");

            for (int round = 0; round < 2 && !cancelled; round++) {
                sendSock.send(new DatagramPacket(devSearch, devSearch.length, bcast, 10008));
                sendSock.send(new DatagramPacket(grpSearch, grpSearch.length, bcast, 10008));

                long deadline = System.currentTimeMillis() + 1800;
                byte[] buf = new byte[2048];
                while (!cancelled && System.currentTimeMillis() < deadline) {
                    try {
                        DatagramPacket rx = new DatagramPacket(buf, buf.length);
                        listenSock.receive(rx);
                        String text = new String(rx.getData(), 0, rx.getLength(), StandardCharsets.UTF_8).trim();
                        String senderIp = rx.getAddress().getHostAddress();
                        DiscoveredCamera cam = parseV380DiscoveryPayload(text, senderIp);
                        emitOrUpgrade(foundMap, cam, callback);
                    } catch (Exception timeout) {
                        // continue until deadline
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            activeV380ListenSock = null;
            closeQuietly(listenSock);
            closeQuietly(sendSock);
        }
    }

    public static DiscoveredCamera parseV380DiscoveryPayload(String payload, String fallbackIp) {
        if (payload == null) return null;
        String clean = payload.replace('\0', ' ').trim();
        if (clean.isEmpty()) return null;

        String ip = (fallbackIp != null && !fallbackIp.isEmpty()) ? fallbackIp : "";
        String mac = "";
        String devId = "";

        String[] tokens = clean.split("\\^");
        for (String t : tokens) {
            String tok = t.trim();
            if (tok.isEmpty()) continue;
            if (IPV4_PATTERN.matcher(tok).matches() && !tok.startsWith("255.") && !tok.equals("0.0.0.0")) {
                if (ip.isEmpty()) {
                    ip = tok;
                }
            } else if (MAC_PATTERN.matcher(tok).matches() && mac.isEmpty()) {
                mac = tok.toLowerCase();
            } else if (tok.matches("\\d{7,10}") && devId.isEmpty()) {
                devId = tok;
            }
        }

        if (mac.isEmpty()) {
            Matcher mm = MAC_PATTERN.matcher(clean);
            if (mm.find()) mac = mm.group().toLowerCase();
        }
        if (devId.isEmpty()) {
            Matcher dm = DEVID_PATTERN.matcher(clean);
            if (dm.find()) devId = dm.group(1);
        }
        if (ip.isEmpty()) {
            Matcher im = IPV4_PATTERN.matcher(clean);
            if (im.find()) ip = im.group();
        }

        if (ip.isEmpty() || !UrlSanitizer.isPrivateLanHost(ip)) return null;
        boolean hasV380Marker = clean.contains("NVDEV") || !devId.isEmpty();
        return new DiscoveredCamera(
                ip, 8800, devId, mac, CameraProfile.PROTO_V380,
                "Cámara V380 Pro", "",
                hasV380Marker,
                "Verificada por respuesta UDP V380 (puerto 10008)"
        );
    }

    private void discoverOnvifWs(Map<String, DiscoveredCamera> foundMap, Callback callback) {
        try (DatagramSocket sock = new DatagramSocket()) {
            activeOnvifSock = sock;
            sock.setSoTimeout(500);
            String uuid = UUID.randomUUID().toString();
            String probe = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<e:Envelope xmlns:e=\"http://www.w3.org/2003/05/soap-envelope\" "
                    + "xmlns:w=\"http://schemas.xmlsoap.org/ws/2004/08/addressing\" "
                    + "xmlns:d=\"http://schemas.xmlsoap.org/ws/2005/04/discovery\" "
                    + "xmlns:dn=\"http://www.onvif.org/ver10/network/wsdl\">"
                    + "<e:Header><w:MessageID>uuid:" + uuid + "</w:MessageID>"
                    + "<w:To e:mustUnderstand=\"true\">urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>"
                    + "<w:Action a:mustUnderstand=\"true\" xmlns:a=\"http://schemas.xmlsoap.org/ws/2004/08/addressing\">"
                    + "http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action></e:Header>"
                    + "<e:Body><d:Probe><d:Types>dn:NetworkVideoTransmitter</d:Types></d:Probe></e:Body></e:Envelope>";

            byte[] data = probe.getBytes(StandardCharsets.UTF_8);
            InetAddress multicast = InetAddress.getByName("239.255.255.250");
            sock.send(new DatagramPacket(data, data.length, multicast, 3702));

            long deadline = System.currentTimeMillis() + 3000;
            byte[] buf = new byte[4096];
            while (!cancelled && System.currentTimeMillis() < deadline) {
                try {
                    DatagramPacket rx = new DatagramPacket(buf, buf.length);
                    sock.receive(rx);
                    String xml = new String(rx.getData(), 0, rx.getLength(), StandardCharsets.UTF_8);
                    String ip = rx.getAddress().getHostAddress();
                    DiscoveredCamera cam = CameraDiscoveryManager.parseOnvifProbeMatchSafe(xml, ip);
                    if (cam == null) cam = parseOnvifProbeMatch(xml, ip);
                    emitOrUpgrade(foundMap, cam, callback);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        } finally {
            activeOnvifSock = null;
        }
    }

    public static DiscoveredCamera parseOnvifProbeMatch(String xml, String senderIp) {
        if (xml == null || senderIp == null || !UrlSanitizer.isPrivateLanHost(senderIp)) return null;
        DiscoveredCamera safe = CameraDiscoveryManager.parseOnvifProbeMatchSafe(xml, senderIp);
        if (safe != null) return safe;
        boolean matches = xml.contains("NetworkVideoTransmitter")
                || xml.toLowerCase().contains("onvif")
                || xml.contains("XAddrs");
        if (!matches) return null;

        String xaddrNote = "Verificada vía ONVIF WS-Discovery (ruta RTSP debe confirmarse)";
        Matcher m = XADDRS_PATTERN.matcher(xml);
        if (m.find()) {
            String xaddr = m.group(1).trim();
            if (!xaddr.isEmpty()) {
                xaddrNote = "ONVIF verificado (" + xaddr + ") • ruta RTSP sugerida";
            }
        }
        return new DiscoveredCamera(
                senderIp, 554, "", "", CameraProfile.PROTO_RTSP,
                "Cámara ONVIF", "rtsp://" + senderIp + ":554/live/ch00_0",
                true, xaddrNote
        );
    }

    private void probeLocalSubnet(LanInterface lan, Map<String, DiscoveredCamera> foundMap, Callback callback) {
        List<String> targets = computeSubnetHosts(lan.localIp, lan.prefixLength, MAX_SUBNET_HOSTS);
        if (targets.isEmpty()) return;

        probePool = Executors.newFixedThreadPool(28);
        for (final String targetIp : targets) {
            if (cancelled) break;
            if (targetIp.equals(lan.localIp)) continue;
            probePool.submit(() -> {
                if (cancelled) return;
                if (isPortOpen(targetIp, 8800, 220)) {
                    emitOrUpgrade(foundMap, new DiscoveredCamera(
                            targetIp, 8800, "", "", CameraProfile.PROTO_V380,
                            "Posible cámara V380 (puerto 8800 abierto)", "",
                            false, "Solo puerto TCP 8800 abierto — modelo sin confirmar"
                    ), callback);
                }
                if (isPortOpen(targetIp, 554, 220)) {
                    emitOrUpgrade(foundMap, new DiscoveredCamera(
                            targetIp, 554, "", "", CameraProfile.PROTO_RTSP,
                            "Posible cámara RTSP (puerto 554 abierto)",
                            "rtsp://" + targetIp + ":554/",
                            false, "Solo puerto TCP 554 abierto — ruta RTSP sin verificar"
                    ), callback);
                }
            });
        }
        probePool.shutdown();
        try {
            probePool.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            probePool.shutdownNow();
        }
    }

    public static final class LanInterface {
        public final String localIp;
        public final int prefixLength;
        public final String broadcastIp;

        public LanInterface(String localIp, int prefixLength, String broadcastIp) {
            this.localIp = localIp;
            this.prefixLength = prefixLength;
            this.broadcastIp = broadcastIp;
        }
    }

    public static List<String> computeSubnetHosts(String localIp, int prefixLength, int maxHosts) {
        List<String> hosts = new ArrayList<>();
        if (!UrlSanitizer.isPrivateLanHost(localIp)) return hosts;
        int ipInt = ipv4ToInt(localIp);
        if (ipInt == 0) return hosts;

        int effectivePrefix = Math.max(23, Math.min(30, prefixLength > 0 ? prefixLength : 24));
        int mask = (effectivePrefix == 0) ? 0 : (0xFFFFFFFF << (32 - effectivePrefix));
        int network = ipInt & mask;
        int broadcast = network | (~mask);

        int count = 0;
        for (long cur = (network & 0xFFFFFFFFL) + 1; cur < (broadcast & 0xFFFFFFFFL) && count < maxHosts; cur++) {
            hosts.add(intToIpv4((int) cur));
            count++;
        }
        return hosts;
    }

    public static int ipv4ToInt(String ip) {
        if (ip == null) return 0;
        String[] p = ip.split("\\.");
        if (p.length != 4) return 0;
        try {
            int a = Integer.parseInt(p[0]);
            int b = Integer.parseInt(p[1]);
            int c = Integer.parseInt(p[2]);
            int d = Integer.parseInt(p[3]);
            if (a < 0 || a > 255 || b < 0 || b > 255 || c < 0 || c > 255 || d < 0 || d > 255) return 0;
            return (a << 24) | (b << 16) | (c << 8) | d;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static String intToIpv4(int v) {
        return ((v >>> 24) & 0xFF) + "."
                + ((v >>> 16) & 0xFF) + "."
                + ((v >>> 8) & 0xFF) + "."
                + (v & 0xFF);
    }

    public static List<LanInterface> findAllActivePrivateLans() {
        List<LanInterface> lans = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback() || iface.isVirtual()) continue;
                for (InterfaceAddress ia : iface.getInterfaceAddresses()) {
                    InetAddress addr = ia.getAddress();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String ip = addr.getHostAddress();
                        if (UrlSanitizer.isPrivateLanHost(ip)) {
                            String bcast = ia.getBroadcast() != null ? ia.getBroadcast().getHostAddress() : "255.255.255.255";
                            lans.add(new LanInterface(ip, ia.getNetworkPrefixLength(), bcast));
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return lans;
    }

    private static LanInterface findActivePrivateLan() {
        List<LanInterface> lans = findAllActivePrivateLans();
        return lans.isEmpty() ? null : lans.get(0);
    }

    private static boolean isPortOpen(String ip, int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), timeoutMs);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void closeQuietly(DatagramSocket sock) {
        if (sock != null) {
            try { sock.close(); } catch (Exception ignored) {}
        }
    }

    private static byte[] buildPaddedAscii(String s, int totalLen) {
        byte[] out = new byte[totalLen];
        byte[] raw = s.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(raw, 0, out, 0, Math.min(raw.length, totalLen));
        return out;
    }
}
