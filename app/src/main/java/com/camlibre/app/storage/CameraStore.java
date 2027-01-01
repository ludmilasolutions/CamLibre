package com.camlibre.app.storage;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import com.camlibre.app.model.CameraProfile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class CameraStore {
    private static final String PREFS_NAME = "camlibre_prefs";
    private static final String KEY_CAMERAS = "saved_cameras_json";

    public static final String CESHI_INI_CONTENT =
            "[CONST_PARAM]\r\n" +
            "rtsp=1\r\n" +
            "onvif=1\r\n";

    private final SharedPreferences prefs;

    public CameraStore(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public List<CameraProfile> loadAll() {
        List<CameraProfile> result = new ArrayList<>();
        String raw = prefs.getString(KEY_CAMERAS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj != null) {
                    result.add(CameraProfile.fromJson(obj));
                }
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    public void saveAll(List<CameraProfile> list) {
        JSONArray arr = new JSONArray();
        for (CameraProfile p : list) {
            try {
                arr.put(p.toJson());
            } catch (Exception ignored) {
            }
        }
        prefs.edit().putString(KEY_CAMERAS, arr.toString()).apply();
    }

    public void upsert(CameraProfile profile) {
        List<CameraProfile> list = loadAll();
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(profile.id)) {
                list.set(i, profile);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            list.add(0, profile);
        }
        saveAll(list);
    }

    public void delete(String id) {
        List<CameraProfile> list = loadAll();
        List<CameraProfile> filtered = new ArrayList<>();
        for (CameraProfile p : list) {
            if (!p.id.equals(id)) {
                filtered.add(p);
            }
        }
        saveAll(filtered);
    }

    public CameraProfile findById(String id) {
        if (id == null) return null;
        for (CameraProfile p : loadAll()) {
            if (id.equals(p.id)) {
                return p;
            }
        }
        return null;
    }

    /**
     * Exports ceshi.ini to Downloads/CamLibre so users with V380 cameras can copy it
     * to the root of a microSD card to unlock standard RTSP & ONVIF on compatible firmwares.
     */
    public static String exportCeshiIni(Context context) throws Exception {
        byte[] bytes = CESHI_INI_CONTENT.getBytes(StandardCharsets.US_ASCII);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, "ceshi.ini");
            values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CamLibre");
            Uri uri = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new Exception("No se pudo crear ceshi.ini en Descargas");
            }
            try (OutputStream os = context.getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new Exception("Error abriendo archivo");
                os.write(bytes);
            }
            return "Descargas/CamLibre/ceshi.ini";
        } else {
            File dir = new File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "CamLibre");
            if (!dir.exists()) dir.mkdirs();
            File out = new File(dir, "ceshi.ini");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(bytes);
            }
            return out.getAbsolutePath();
        }
    }
}
