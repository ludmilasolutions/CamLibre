package org.json;

import java.util.ArrayList;
import java.util.List;

/**
 * Minimal RFC 8259 JSONArray runtime for desktop JVM unit tests (replaces android.jar stubs).
 */
public class JSONArray {
    private final List<Object> list = new ArrayList<>();

    public JSONArray() {}

    public JSONArray(String json) throws JSONException {
        Object parsed = MiniJsonParser.parse(json);
        if (!(parsed instanceof JSONArray)) {
            throw new JSONException("Expected JSON array");
        }
        this.list.addAll(((JSONArray) parsed).list);
    }

    public JSONArray put(Object value) {
        list.add(value);
        return this;
    }

    public int length() { return list.size(); }

    public JSONObject optJSONObject(int index) {
        if (index < 0 || index >= list.size()) return null;
        Object v = list.get(index);
        return (v instanceof JSONObject) ? (JSONObject) v : null;
    }

    public JSONObject getJSONObject(int index) throws JSONException {
        JSONObject o = optJSONObject(index);
        if (o == null) throw new JSONException("Value at " + index + " is not a JSONObject");
        return o;
    }

    public String optString(int index, String fallback) {
        if (index < 0 || index >= list.size()) return fallback;
        Object v = list.get(index);
        return (v == null) ? fallback : String.valueOf(v);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(MiniJsonParser.stringify(list.get(i)));
        }
        sb.append(']');
        return sb.toString();
    }
}
