package com.camlibre.app.security;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sanitizes camera URLs and error messages so embedded credentials, passwords,
 * and tokens never leak into subtitles, UI alerts, logs, or diagnostic reports.
 */
public final class UrlSanitizer {

    // Matches scheme://userinfo@host...
    private static final Pattern EMBEDDED_CREDS_PATTERN =
            Pattern.compile("([a-zA-Z][a-zA-Z0-9+.-]*://)([^/@\\s]+)@");

    private UrlSanitizer() {}

    public static final class ParsedUrl {
        public final String cleanUrl;
        public final String username;
        public final String password;
        public final boolean hadEmbeddedCredentials;

        public ParsedUrl(String cleanUrl, String username, String password, boolean hadEmbeddedCredentials) {
            this.cleanUrl = cleanUrl;
            this.username = username;
            this.password = password;
            this.hadEmbeddedCredentials = hadEmbeddedCredentials;
        }
    }

    /**
     * Extracts user:pass from a URL if present and returns a clean credential-free URL.
     */
    public static ParsedUrl extractAndStripCredentials(String rawUrl) {
        if (rawUrl == null) {
            return new ParsedUrl("", "", "", false);
        }
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()) {
            return new ParsedUrl("", "", "", false);
        }

        Matcher m = EMBEDDED_CREDS_PATTERN.matcher(trimmed);
        if (!m.find()) {
            return new ParsedUrl(trimmed, "", "", false);
        }

        String userInfo = m.group(2);
        String user = "";
        String pass = "";
        if (userInfo != null) {
            int colon = userInfo.indexOf(':');
            if (colon >= 0) {
                user = decodeSafe(userInfo.substring(0, colon));
                pass = decodeSafe(userInfo.substring(colon + 1));
            } else {
                user = decodeSafe(userInfo);
            }
        }
        String clean = trimmed.substring(0, m.start()) + m.group(1) + trimmed.substring(m.end());
        return new ParsedUrl(clean, user, pass, true);
    }

    /**
     * Replaces any embedded user:pass@ inside any URL with ***@ for safe UI display.
     */
    public static String maskUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty()) return "";
        return EMBEDDED_CREDS_PATTERN.matcher(rawUrl).replaceAll("$1***@");
    }

    /**
     * Sanitizes arbitrary log/error text by masking URL credentials and any known secret strings.
     */
    public static String sanitizeText(String text, String... secrets) {
        if (text == null) return "";
        String out = maskUrl(text);
        if (secrets != null) {
            for (String secret : secrets) {
                if (secret != null && secret.length() >= 3) {
                    out = out.replace(secret, "[REDACTED]");
                }
            }
        }
        // Mask Authorization headers or digest/basic tokens if ever captured
        out = out.replaceAll("(?i)(Authorization:\\s*(?:Basic|Digest|Bearer)\\s+)[^\\r\\n]+", "$1[REDACTED]");
        out = out.replaceAll("(?i)(response=\")[^\"]+(\")", "$1[REDACTED]$2");
        out = out.replaceAll("(?i)(password[=:\\s]+)[^\\s,&;]+", "$1[REDACTED]");
        return out;
    }

    /**
     * Checks whether a hostname or IPv4 address belongs to a private RFC 1918 / link-local / loopback LAN.
     */
    public static boolean isPrivateLanHost(String host) {
        if (host == null || host.trim().isEmpty()) return false;
        String h = host.trim().toLowerCase();
        if (h.equals("localhost") || h.endsWith(".local") || h.endsWith(".lan")) {
            return true;
        }
        String[] parts = h.split("\\.");
        if (parts.length != 4) return false;
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            int c = Integer.parseInt(parts[2]);
            int d = Integer.parseInt(parts[3]);
            if (a < 0 || a > 255 || b < 0 || b > 255 || c < 0 || c > 255 || d < 0 || d > 255) {
                return false;
            }
            if (a == 10) return true;
            if (a == 172 && b >= 16 && b <= 31) return true;
            if (a == 192 && b == 168) return true;
            if (a == 169 && b == 254) return true;
            if (a == 127) return true;
            return false;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public static String extractHost(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return "";
        try {
            URI uri = new URI(extractAndStripCredentials(rawUrl).cleanUrl);
            return uri.getHost() != null ? uri.getHost() : "";
        } catch (Exception e) {
            return "";
        }
    }

    private static String decodeSafe(String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return s;
        }
    }
}
