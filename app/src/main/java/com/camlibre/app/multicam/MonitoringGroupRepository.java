package com.camlibre.app.multicam;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Persistent Monitoring Groups & Scenes Repository (Fase J).
 * - Zero auto-created fake groups.
 * - Deleting a group NEVER deletes underlying CameraProfile entries.
 * - Non-destructive storage using pluggable Backend for JVM testability.
 */
public class MonitoringGroupRepository {

    public static final String PREFS_NAME = "camlibre_monitoring_groups_v1";
    public static final String KEY_GROUPS = "monitoring_groups_json";

    public static final class MonitoringGroup {
        public String id;
        public String name;
        public List<String> cameraIds;
        public MonitoringLayout layout;
        public boolean preferSubStreams;
        public boolean favorite;

        public MonitoringGroup() {
            this.id = UUID.randomUUID().toString();
            this.name = "";
            this.cameraIds = new ArrayList<>();
            this.layout = MonitoringLayout.GRID_4;
            this.preferSubStreams = true;
            this.favorite = false;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("schemaVersion", 1);
            o.put("id", id);
            o.put("name", name != null ? name : "");
            o.put("layout", (layout != null ? layout : MonitoringLayout.GRID_4).name());
            o.put("preferSubStreams", preferSubStreams);
            o.put("favorite", favorite);
            JSONArray ids = new JSONArray();
            if (cameraIds != null) {
                for (String cid : cameraIds) {
                    if (cid != null && !cid.isEmpty()) ids.put(cid);
                }
            }
            o.put("cameraIds", ids);
            return o;
        }

        public static MonitoringGroup fromJson(JSONObject o) {
            MonitoringGroup g = new MonitoringGroup();
            g.id = o.optString("id", UUID.randomUUID().toString());
            g.name = o.optString("name", "");
            g.layout = MonitoringLayout.fromId(o.optString("layout", "GRID_4"));
            g.preferSubStreams = o.optBoolean("preferSubStreams", true);
            g.favorite = o.optBoolean("favorite", false);
            g.cameraIds = new ArrayList<>();
            String rawIds = o.optString("cameraIds", "");
            if (rawIds.startsWith("[")) {
                try {
                    JSONArray arr = new JSONArray(rawIds);
                    for (int i = 0; i < arr.length(); i++) {
                        String cid = arr.optString(i, "");
                        if (!cid.isEmpty() && !g.cameraIds.contains(cid)) {
                            g.cameraIds.add(cid);
                        }
                    }
                } catch (Exception ignored) {}
            }
            return g;
        }
    }

    public interface Backend {
        String getString(String key, String def);
        void putString(String key, String val);
    }

    public static final class InMemoryBackend implements Backend {
        private String stored = "[]";
        @Override public String getString(String key, String def) { return stored != null ? stored : def; }
        @Override public void putString(String key, String val) { stored = val; }
    }

    private final Backend backend;

    public MonitoringGroupRepository(Context context) {
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.backend = new Backend() {
            @Override public String getString(String key, String def) { return sp.getString(key, def); }
            @Override public void putString(String key, String val) { sp.edit().putString(key, val).apply(); }
        };
    }

    public MonitoringGroupRepository(Backend backend) {
        this.backend = backend;
    }

    public synchronized List<MonitoringGroup> loadAll() {
        String raw = backend.getString(KEY_GROUPS, "[]");
        List<MonitoringGroup> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(MonitoringGroup.fromJson(o));
            }
        } catch (Exception ignored) {}
        // Favorites first, then alphabetical
        Collections.sort(out, (a, b) -> {
            if (a.favorite != b.favorite) return a.favorite ? -1 : 1;
            String na = a.name != null ? a.name : "";
            String nb = b.name != null ? b.name : "";
            return na.compareToIgnoreCase(nb);
        });
        return out;
    }

    public synchronized void upsert(MonitoringGroup group) {
        if (group == null) return;
        List<MonitoringGroup> all = loadAll();
        boolean replaced = false;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(group.id)) {
                all.set(i, group);
                replaced = true;
                break;
            }
        }
        if (!replaced) all.add(group);
        saveAll(all);
    }

    /**
     * Deletes ONLY the monitoring group metadata; never touches CameraStore profiles.
     */
    public synchronized void deleteGroup(String groupId) {
        if (groupId == null) return;
        List<MonitoringGroup> all = loadAll();
        List<MonitoringGroup> kept = new ArrayList<>();
        for (MonitoringGroup g : all) {
            if (!g.id.equals(groupId)) kept.add(g);
        }
        saveAll(kept);
    }

    /**
     * Non-destructively removes a deleted cameraId from groups that referenced it.
     */
    public synchronized void pruneCameraId(String deletedCameraId) {
        if (deletedCameraId == null) return;
        List<MonitoringGroup> all = loadAll();
        boolean changed = false;
        for (MonitoringGroup g : all) {
            if (g.cameraIds.remove(deletedCameraId)) changed = true;
        }
        if (changed) saveAll(all);
    }

    public static void reorderCamera(MonitoringGroup group, int fromIndex, int toIndex) {
        if (group == null || group.cameraIds == null) return;
        int sz = group.cameraIds.size();
        if (fromIndex < 0 || fromIndex >= sz || toIndex < 0 || toIndex >= sz || fromIndex == toIndex) return;
        String moved = group.cameraIds.remove(fromIndex);
        group.cameraIds.add(toIndex, moved);
    }

    private void saveAll(List<MonitoringGroup> list) {
        JSONArray arr = new JSONArray();
        for (MonitoringGroup g : list) {
            try { arr.put(g.toJson()); } catch (Exception ignored) {}
        }
        backend.putString(KEY_GROUPS, arr.toString());
    }
}
