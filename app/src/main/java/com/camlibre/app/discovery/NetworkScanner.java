package com.camlibre.app.discovery;

import android.content.Context;
import android.net.wifi.WifiManager;

import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.model.DiscoveredCamera;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 3-in-1 Wi-Fi LAN Camera Scanner:
 * 1. V380 / Macrovideo UDP Broadcast (port 10008 -> 10009, NVDEVSEARCH^100)
 * 2. ONVIF WS-Discovery Multicast (239.255.255.250:3702)
 * 3. Fast /24 LAN TCP probe on ports 8800 (V380) and 554 (RTSP)
 */
public class NetworkScanner {

    public interface Callback {
        void onCameraFound(DiscoveredCamera camera);
        void onProgress(String message);
        void onFinished(int totalFound);
    }

    private static final Pattern IPV4_PATTERN = Pattern.compile("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b");
    private static final Pattern MAC_PATTERN = Pattern.compile("\\b(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}\\b");
    private static final Pattern DEVID_PATTERN = Pattern.compile("\\b(\\d{7,10})\\b");

    private final Context context;
    private volatile boolean cancelled = false;

    public NetworkScanner(Context context) {
        this.context = context.getApplicationContext();
    }

    public void cancel() {
        cancelled = true;
    }

    public void scanAsync(Callback callback) {
        new Thread(() -> runScan(callback), "CamLibre-Scanner").start();
    }

    private void runScan(Callback callback) {
        WifiManager.MulticastLock multicastLock = null;
        Set<String> seen = Collections.synchronizedSet(new HashSet<>());
        try {
            WifiManager wm = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                multicastLock = wm.createMulticastLock("CamLibreDiscovery");
                multicastLock.setReferenceCounted(true);
                multicastLock.acquire();
            }

            ExecutorService pool = Executors.newFixedThreadPool(3);
            callback.onProgress("Buscando cámaras V380, ONVIF y RTSP en tu Wi-Fi...");

            pool.submit(() -> discoverV380Udp(seen, callback));
            pool.submit(() -> discoverOnvifWs(seen, callback));
            pool.submit(() -> probeLocalSubnet(seen, callback));

            pool.shutdown();
            pool.awaitTermination(8, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        } finally {
            if (multicastLock != null && multicastLock.isHeld()) {
                try { multicastLock.release(); } catch (Exception ignored) {}
            }
            callback.onFinished(seen.size());
        }
    }

    private void emitIfNew(Set<String> seen, DiscoveredCamera cam, Callback callback) {
        if (cam == null || cam.ip == null || cam.ip.isEmpty()) return;
        if (seen.add(cam.getUniqueKey())) {
            callback.onCameraFound(cam);
        }
    }

    private void discoverV380Udp(Set<String> seen, Callback callback) {
        DatagramSocket listenSock = null;
        DatagramSocket sendSock = null;
        try {
            listenSock = new DatagramSocket(null);
            listenSock.setReuseAddress(true);
            listenSock.bind(new InetSocketAddress(10009));
            listenSock.setSoTimeout(400);

            sendSock = new DatagramSocket();
            sendSock.setBroadcast(true);

            byte[] devSearch = buildPaddedAscii("NVDEVSEARCH^100", 128);
            byte[] grpSearch = buildPaddedAscii("NVGROUPSEARCH^100^0", 128);
            InetAddress broadcast = InetAddress.getByName("255.255.255.255");

            for (int round = 0; round < 2 && !cancelled; round++) {
                sendSock.send(new DatagramPacket(devSearch, devSearch.length, broadcast, 10008));
                sendSock.send(new DatagramPacket(grpSearch, grpSearch.length, broadcast, 10008));

                long deadline = System.currentTimeMillis() + 1800;
                byte[] buf = new byte[2048];
                while (!cancelled && System.currentTimeMillis() < deadline) {
                    try {
                        DatagramPacket rx = new DatagramPacket(buf, buf.length);
                        listenSock.receive(rx);
                        String text = new String(rx.getData(), 0, rx.getLength(), StandardCharsets.UTF_8).trim();
                        String senderIp = rx.getAddress().getHostAddress();
                        DiscoveredCamera cam = parseV380DiscoveryPayload(text, senderIp);
                        emitIfNew(seen, cam, callback);
                    } catch (Exception timeout) {
                        // keep waiting until deadline
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (listenSock != null) listenSock.close();
            if (sendSock != null) sendSock.close();
        }
    }

    public static DiscoveredCamera parseV380DiscoveryPayload(String payload, String fallbackIp) {
        if (payload == null) return null;
        String clean = payload.replace('\0', ' ').trim();
        String ip = (fallbackIp != null && !fallbackIp.isEmpty()) ? fallbackIp : "";
        String mac = "";
        String devId = "";

        // V380 typically replies with caret-separated fields like:
        // NVDEVSEARCH^100^192.168.1.50^255.255.255.0^192.168.1.1^8800^12345678^aa:bb:cc:dd:ee:ff...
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

        if (ip.isEmpty()) return null;
        return new DiscoveredCamera(ip, 8800, devId, mac, CameraProfile.PROTO_V380, "Cámara V380 Pro", "");
    }

    private void discoverOnvifWs(Set<String> seen, Callback callback) {
        try (DatagramSocket sock = new DatagramSocket()) {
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
                    if (xml.contains("onvif") || xml.contains("NetworkVideoTransmitter") || xml.contains("XAddrs")) {
                        String rtspUrl = "rtsp://" + ip + ":554/live/ch00_0";
                        emitIfNew(seen, new DiscoveredCamera(
                                ip, 554, "", "", CameraProfile.PROTO_RTSP, "Cámara ONVIF / RTSP", rtspUrl
                        ), callback);
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void probeLocalSubnet(Set<String> seen, Callback callback) {
        String localIp = findLocalIpv4();
        if (localIp == null) return;
        int lastDot = localIp.lastIndexOf('.');
        if (lastDot < 0) return;
        String prefix = localIp.substring(0, lastDot + 1);

        ExecutorService workers = Executors.newFixedThreadPool(32);
        for (int host = 1; host <= 254 && !cancelled; host++) {
            final String targetIp = prefix + host;
            if (targetIp.equals(localIp)) continue;
            workers.submit(() -> {
                if (cancelled) return;
                if (isPortOpen(targetIp, 8800, 220)) {
                    emitIfNew(seen, new DiscoveredCamera(
                            targetIp, 8800, "", "", CameraProfile.PROTO_V380, "Cámara V380 (Puerto 8800)", ""
                    ), callback);
                }
                if (isPortOpen(targetIp, 554, 220)) {
                    emitIfNew(seen, new DiscoveredCamera(
                            targetIp, 554, "", "", CameraProfile.PROTO_RTSP,
                            "Cámara RTSP (Puerto 554)", "rtsp://" + targetIp + ":554/live/ch00_0"
                    ), callback);
                }
            });
        }
        workers.shutdown();
        try {
            workers.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {}
    }

    private static boolean isPortOpen(String ip, int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), timeoutMs);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String findLocalIpv4() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback()) continue;
                Enumeration<InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String ip = addr.getHostAddress();
                        if (ip != null && (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172."))) {
                            return ip;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static byte[] buildPaddedAscii(String s, int totalLen) {
        byte[] out = new byte[totalLen];
        byte[] raw = s.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(raw, 0, out, 0, Math.min(raw.length, totalLen));
        return out;
    }
}
