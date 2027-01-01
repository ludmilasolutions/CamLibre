package org.json;

final class MiniJsonParser {
    private final String s;
    private int pos = 0;

    private MiniJsonParser(String s) { this.s = s != null ? s : ""; }

    static Object parse(String json) throws JSONException {
        MiniJsonParser p = new MiniJsonParser(json);
        Object val = p.parseValue();
        p.skipWs();
        if (p.pos != p.s.length()) throw new JSONException("Trailing characters at " + p.pos);
        return val;
    }

    private void skipWs() {
        while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
    }

    private Object parseValue() throws JSONException {
        skipWs();
        if (pos >= s.length()) throw new JSONException("Unexpected EOF");
        char c = s.charAt(pos);
        if (c == '{') return parseObject();
        if (c == '[') return parseArray();
        if (c == '"') return parseString();
        if (c == 't' && s.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
        if (c == 'f' && s.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
        if (c == 'n' && s.startsWith("null", pos)) { pos += 4; return null; }
        if (c == '-' || Character.isDigit(c)) return parseNumber();
        throw new JSONException("Unexpected char '" + c + "' at " + pos);
    }

    private JSONObject parseObject() throws JSONException {
        pos++; // '{'
        JSONObject obj = new JSONObject();
        skipWs();
        if (pos < s.length() && s.charAt(pos) == '}') { pos++; return obj; }
        while (true) {
            skipWs();
            String key = parseString();
            skipWs();
            if (pos >= s.length() || s.charAt(pos) != ':') throw new JSONException("Expected ':' at " + pos);
            pos++;
            Object val = parseValue();
            obj.put(key, val);
            skipWs();
            if (pos >= s.length()) throw new JSONException("Unterminated object");
            char c = s.charAt(pos++);
            if (c == '}') return obj;
            if (c != ',') throw new JSONException("Expected ',' or '}' at " + (pos - 1));
        }
    }

    private JSONArray parseArray() throws JSONException {
        pos++; // '['
        JSONArray arr = new JSONArray();
        skipWs();
        if (pos < s.length() && s.charAt(pos) == ']') { pos++; return arr; }
        while (true) {
            arr.put(parseValue());
            skipWs();
            if (pos >= s.length()) throw new JSONException("Unterminated array");
            char c = s.charAt(pos++);
            if (c == ']') return arr;
            if (c != ',') throw new JSONException("Expected ',' or ']' at " + (pos - 1));
        }
    }

    private String parseString() throws JSONException {
        if (pos >= s.length() || s.charAt(pos) != '"') throw new JSONException("Expected '\"' at " + pos);
        pos++;
        StringBuilder sb = new StringBuilder();
        while (pos < s.length()) {
            char c = s.charAt(pos++);
            if (c == '"') return sb.toString();
            if (c == '\\') {
                if (pos >= s.length()) throw new JSONException("Unterminated escape");
                char e = s.charAt(pos++);
                switch (e) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        String hex = s.substring(pos, pos + 4);
                        pos += 4;
                        sb.append((char) Integer.parseInt(hex, 16));
                        break;
                    default: sb.append(e); break;
                }
            } else {
                sb.append(c);
            }
        }
        throw new JSONException("Unterminated string");
    }

    private Number parseNumber() throws JSONException {
        int start = pos;
        if (s.charAt(pos) == '-') pos++;
        while (pos < s.length() && (Character.isDigit(s.charAt(pos)) || s.charAt(pos) == '.'
                || s.charAt(pos) == 'e' || s.charAt(pos) == 'E' || s.charAt(pos) == '+' || s.charAt(pos) == '-')) {
            pos++;
        }
        String raw = s.substring(start, pos);
        try {
            if (raw.contains(".") || raw.contains("e") || raw.contains("E")) return Double.parseDouble(raw);
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw new JSONException("Invalid number: " + raw, e);
        }
    }

    static String quote(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default: sb.append(c); break;
            }
        }
        sb.append('"');
        return sb.toString();
    }

    static String stringify(Object v) {
        if (v == null) return "null";
        if (v instanceof String) return quote((String) v);
        if (v instanceof Number || v instanceof Boolean || v instanceof JSONObject || v instanceof JSONArray) {
            return v.toString();
        }
        return quote(String.valueOf(v));
    }
}
