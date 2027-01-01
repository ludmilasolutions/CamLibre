package com.camlibre.app.protocol.onvif;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Base64;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * ONVIF authentication helpers:
 * - WS-Security UsernameToken (PasswordDigest with SHA-1 and camera clock-offset compensation)
 * - HTTP Basic & HTTP Digest (MD5, RFC 2069 + RFC 2617 qop=auth)
 */
public final class OnvifAuth {

    private static final SecureRandom RANDOM = new SecureRandom();

    private OnvifAuth() {}

    /**
     * Builds the SOAP <s:Header> WS-Security UsernameToken block.
     * PasswordDigest = Base64(SHA-1(nonceBytes + createdUtcUtf8 + passwordUtf8))
     */
    public static String buildWsSecurityHeader(String username, String password, long clockOffsetMs) throws Exception {
        if (username == null || username.isEmpty()) {
            return "";
        }
        String safePass = password != null ? password : "";
        byte[] nonce = new byte[16];
        RANDOM.nextBytes(nonce);

        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        String created = iso.format(new Date(System.currentTimeMillis() + clockOffsetMs));

        String digestB64 = computePasswordDigest(nonce, created, safePass);
        String nonceB64 = Base64.getEncoder().encodeToString(nonce);

        return "<s:Header>"
                + "<Security s:mustUnderstand=\"1\" xmlns=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd\">"
                + "<UsernameToken>"
                + "<Username>" + OnvifXmlSecurity.xmlEscape(username) + "</Username>"
                + "<Password Type=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest\">"
                + digestB64 + "</Password>"
                + "<Nonce EncodingType=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary\">"
                + nonceB64 + "</Nonce>"
                + "<Created xmlns=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd\">"
                + created + "</Created>"
                + "</UsernameToken>"
                + "</Security>"
                + "</s:Header>";
    }

    public static String computePasswordDigest(byte[] nonceBytes, String createdUtc, String password) throws Exception {
        MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
        sha1.update(nonceBytes);
        sha1.update(createdUtc.getBytes(StandardCharsets.UTF_8));
        sha1.update((password != null ? password : "").getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(sha1.digest());
    }

    public static String buildHttpBasicHeader(String username, String password) {
        String creds = (username != null ? username : "") + ":" + (password != null ? password : "");
        return "Basic " + Base64.getEncoder().encodeToString(creds.getBytes(StandardCharsets.UTF_8));
    }

    public static String buildHttpDigestHeader(String wwwAuthenticate, String method, String path,
                                               String username, String password) throws Exception {
        String realm = extractQuoted(wwwAuthenticate, "realm");
        String nonce = extractQuoted(wwwAuthenticate, "nonce");
        String qop = extractQuoted(wwwAuthenticate, "qop");
        String opaque = extractQuoted(wwwAuthenticate, "opaque");
        if (realm == null || nonce == null) return null;

        String ha1 = md5Hex(username + ":" + realm + ":" + (password != null ? password : ""));
        String ha2 = md5Hex(method + ":" + path);

        StringBuilder sb = new StringBuilder();
        sb.append("Digest username=\"").append(username)
                .append("\", realm=\"").append(realm)
                .append("\", nonce=\"").append(nonce)
                .append("\", uri=\"").append(path).append("\"");

        if (qop != null && qop.toLowerCase(Locale.US).contains("auth")) {
            byte[] cnBytes = new byte[8];
            RANDOM.nextBytes(cnBytes);
            StringBuilder cn = new StringBuilder(16);
            for (byte b : cnBytes) cn.append(String.format(Locale.US, "%02x", b & 0xFF));
            String cnonce = cn.toString();
            String nc = "00000001";
            String resp = md5Hex(ha1 + ":" + nonce + ":" + nc + ":" + cnonce + ":auth:" + ha2);
            sb.append(", qop=auth, nc=").append(nc)
                    .append(", cnonce=\"").append(cnonce)
                    .append("\", response=\"").append(resp).append("\"");
        } else {
            String resp = md5Hex(ha1 + ":" + nonce + ":" + ha2);
            sb.append(", response=\"").append(resp).append("\"");
        }
        if (opaque != null && !opaque.isEmpty()) {
            sb.append(", opaque=\"").append(opaque).append("\"");
        }
        return sb.toString();
    }

    private static String extractQuoted(String src, String key) {
        if (src == null) return null;
        String marker = key + "=\"";
        int idx = src.indexOf(marker);
        if (idx < 0) return null;
        int start = idx + marker.length();
        int end = src.indexOf('"', start);
        return end > start ? src.substring(start, end) : null;
    }

    private static String md5Hex(String s) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(32);
        for (byte b : d) sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        return sb.toString();
    }
}
