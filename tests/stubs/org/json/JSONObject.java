package org.json;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Minimal RFC 8259 JSONObject runtime for desktop JVM unit tests (replaces android.jar stubs).
 */
public class JSONObject {
    private final Map<String, Object> map = new LinkedHashMap<>();

    public JSONObject() {}

    public JSONObject(String json) throws JSONException {
        Object parsed = MiniJsonParser.parse(json);
        if (!(parsed instanceof JSONObject)) {
            throw new JSONException("Expected JSON object");
        }
        this.map.putAll(((JSONObject) parsed).map);
    }

    public JSONObject put(String name, Object value) throws JSONException {
        if (name == null) throw new JSONException("Null key");
        map.put(name, value);
        return this;
    }

    public JSONObject put(String name, int value) throws JSONException { return put(name, Integer.valueOf(value)); }
    public JSONObject put(String name, long value) throws JSONException { return put(name, Long.valueOf(value)); }
    public JSONObject put(String name, boolean value) throws JSONException { return put(name, Boolean.valueOf(value)); }

    public boolean has(String name) { return map.containsKey(name); }

    public String optString(String name) { return optString(name, ""); }

    public String optString(String name, String fallback) {
        Object v = map.get(name);
        return v == null ? fallback : String.valueOf(v);
    }

    public int optInt(String name, int fallback) {
        Object v = map.get(name);
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof String) {
            try { return Integer.parseInt((String) v); } catch (Exception ignored) {}
        }
        return fallback;
    }

    public long optLong(String name, long fallback) {
        Object v = map.get(name);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try { return Long.parseLong((String) v); } catch (Exception ignored) {}
        }
        return fallback;
    }

    public boolean optBoolean(String name, boolean fallback) {
        Object v = map.get(name);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) return Boolean.parseBoolean((String) v);
        return fallback;
    }

    public String getString(String name) throws JSONException {
        Object v = map.get(name);
        if (v == null) throw new JSONException("No value for " + name);
        return String.valueOf(v);
    }

    public JSONObject optJSONObject(String name) {
        Object v = map.get(name);
        return (v instanceof JSONObject) ? (JSONObject) v : null;
    }

    public JSONArray optJSONArray(String name) {
        Object v = map.get(name);
        return (v instanceof JSONArray) ? (JSONArray) v : null;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(MiniJsonParser.quote(e.getKey())).append(':');
            sb.append(MiniJsonParser.stringify(e.getValue()));
        }
        sb.append('}');
        return sb.toString();
    }
}
