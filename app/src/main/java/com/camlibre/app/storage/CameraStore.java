package com.camlibre.app.storage;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.security.SecureCredentialCipher;
import com.camlibre.app.security.UrlSanitizer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent camera profile repository with authenticated AES-256-GCM encryption
 * via Android Keystore, lossless v1->v2 migration, and non-destructive Keystore error handling.
 */
public class CameraStore {
    public static final String PREFS_NAME = "camlibre_prefs";
    public static final String KEY_CAMERAS = "saved_cameras_json";

    public static final String CESHI_INI_CONTENT =
            "[CONST_PARAM]\r\n" +
            "rtsp=1\r\n" +
            "onvif=1\r\n";

    public interface StorageBackend {
        String getString(String key, String defaultValue);
        boolean putStringSync(String key, String value);
    }

    public static class SharedPreferencesBackend implements StorageBackend {
        private final SharedPreferences prefs;

        public SharedPreferencesBackend(Context context) {
            this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        }

        @Override
        public String getString(String key, String defaultValue) {
            return prefs.getString(key, defaultValue);
        }

        @Override
        public boolean putStringSync(String key, String value) {
            return prefs.edit().putString(key, value).commit();
        }
    }

    public static class InMemoryBackend implements StorageBackend {
        private final Map<String, String> map = new HashMap<>();

        @Override
        public String getString(String key, String defaultValue) {
            return map.containsKey(key) ? map.get(key) : defaultValue;
        }

        @Override
        public boolean putStringSync(String key, String value) {
            map.put(key, value);
            return true;
        }
    }

    private final StorageBackend backend;
    private final SecureCredentialCipher cipher;
    private volatile String lastError;

    public CameraStore(Context context) {
        this(new SharedPreferencesBackend(context), new SecureCredentialCipher());
    }

    public CameraStore(StorageBackend backend, SecureCredentialCipher cipher) {
        this.backend = backend;
        this.cipher = cipher;
    }

    public String getLastError() {
        return lastError;
    }

    /**
     * Loads all camera profiles. Automatically migrates legacy v1 plaintext passwords
     * and embedded URL credentials to AES-256-GCM encrypted v2 records.
     * Never deletes or overwrites stored profiles if Keystore encounters an error.
     */
    public synchronized List<CameraProfile> loadAll() {
        lastError = null;
        List<CameraProfile> result = new ArrayList<>();
        String raw = backend.getString(KEY_CAMERAS, "[]");
        boolean needsMigrationWrite = false;
        boolean migrationBlockedByCryptoError = false;
        JSONArray migratedArray = new JSONArray();

        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;

                CameraProfile p = CameraProfile.fromJsonBase(obj);
                boolean hadPlainPassword = obj.has("password") && !obj.optString("password", "").isEmpty();
                String encPwd = obj.optString("passwordEnc", "");
                int schemaVer = obj.optInt("schemaVersion", 1);

                UrlSanitizer.ParsedUrl parsedUrl = UrlSanitizer.extractAndStripCredentials(p.streamUrl);
                if (parsedUrl.hadEmbeddedCredentials) {
                    p.streamUrl = parsedUrl.cleanUrl;
                    if ((p.username == null || p.username.isEmpty() || "admin".equals(p.username))
                            && !parsedUrl.username.isEmpty()) {
                        p.username = parsedUrl.username;
                    }
                    needsMigrationWrite = true;
                }

                if (SecureCredentialCipher.isEncryptedValue(encPwd)) {
                    try {
                        p.password = cipher.decrypt(encPwd);
                    } catch (SecureCredentialCipher.CredentialCryptoException ce) {
                        p.password = "";
                        p.credentialDecryptFailed = true;
                        lastError = "Error de Android Keystore al descifrar credenciales; perfiles preservados sin modificar.";
                        migrationBlockedByCryptoError = true;
                    }
                } else if (hadPlainPassword || parsedUrl.hadEmbeddedCredentials) {
                    String plain = hadPlainPassword ? obj.optString("password", "") : parsedUrl.password;
                    p.password = plain;
                    needsMigrationWrite = true;
                } else if (schemaVer < CameraProfile.CURRENT_SCHEMA_VERSION) {
                    needsMigrationWrite = true;
                }

                result.add(p);

                if (needsMigrationWrite && !migrationBlockedByCryptoError) {
                    try {
                        String newEnc = (p.password != null && !p.password.isEmpty())
                                ? cipher.encrypt(p.password)
                                : "";
                        migratedArray.put(p.toJsonWithEncryptedPassword(newEnc));
                    } catch (SecureCredentialCipher.CredentialCryptoException ce) {
                        lastError = "No se pudo migrar credenciales a Keystore; se conservaron los datos originales.";
                        migrationBlockedByCryptoError = true;
                    }
                }
            }

            // Persist migrated v2 array ONLY if every single profile migrated cleanly
            if (needsMigrationWrite && !migrationBlockedByCryptoError && migratedArray.length() == result.size()) {
                backend.putStringSync(KEY_CAMERAS, migratedArray.toString());
            }
        } catch (Exception e) {
            lastError = "Error al leer perfiles guardados: " + e.getMessage();
        }
        return result;
    }

    /**
     * Encrypts and persists all profiles atomically. Throws on Keystore encryption failure
     * so existing stored data is never destroyed or downgraded to plaintext.
     */
    public synchronized void saveAll(List<CameraProfile> list) throws SecureCredentialCipher.CredentialCryptoException {
        lastError = null;
        JSONArray arr = new JSONArray();
        try {
            // Preserve raw passwordEnc for profiles whose decrypt temporarily failed
            Map<String, String> preservedEnc = loadExistingEncryptedMap();

            for (CameraProfile p : list) {
                p.normalizeCredentialsFromUrl();
                String enc;
                if (p.credentialDecryptFailed && (p.password == null || p.password.isEmpty())
                        && preservedEnc.containsKey(p.id)) {
                    enc = preservedEnc.get(p.id);
                } else {
                    enc = (p.password != null && !p.password.isEmpty()) ? cipher.encrypt(p.password) : "";
                }
                arr.put(p.toJsonWithEncryptedPassword(enc));
            }
            if (!backend.putStringSync(KEY_CAMERAS, arr.toString())) {
                throw new SecureCredentialCipher.CredentialCryptoException("Error escribiendo preferencias", null);
            }
        } catch (SecureCredentialCipher.CredentialCryptoException ce) {
            lastError = ce.getMessage();
            throw ce;
        } catch (Exception e) {
            lastError = e.getMessage();
            throw new SecureCredentialCipher.CredentialCryptoException("Error serializando perfiles", e);
        }
    }

    public synchronized void upsert(CameraProfile profile) throws SecureCredentialCipher.CredentialCryptoException {
        profile.normalizeCredentialsFromUrl();
        profile.credentialDecryptFailed = false;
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

    public synchronized void delete(String id) throws SecureCredentialCipher.CredentialCryptoException {
        List<CameraProfile> list = loadAll();
        List<CameraProfile> filtered = new ArrayList<>();
        for (CameraProfile p : list) {
            if (!p.id.equals(id)) {
                filtered.add(p);
            }
        }
        saveAll(filtered);
    }

    public synchronized CameraProfile findById(String id) {
        if (id == null) return null;
        for (CameraProfile p : loadAll()) {
            if (id.equals(p.id)) {
                return p;
            }
        }
        return null;
    }

    private Map<String, String> loadExistingEncryptedMap() {
        Map<String, String> map = new HashMap<>();
        try {
            JSONArray arr = new JSONArray(backend.getString(KEY_CAMERAS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && o.has("id") && o.has("passwordEnc")) {
                    map.put(o.optString("id"), o.optString("passwordEnc"));
                }
            }
        } catch (Exception ignored) {}
        return map;
    }

    /**
     * Exports ceshi.ini safely using IS_PENDING on Android 10+ or app-specific Downloads on Android 8-9.
     */
    public static String exportCeshiIni(Context context) throws Exception {
        byte[] bytes = CESHI_INI_CONTENT.getBytes(StandardCharsets.US_ASCII);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, "ceshi.ini");
            values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CamLibre");
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);

            Uri uri = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new Exception("No se pudo crear ceshi.ini en Descargas");
            }
            try {
                try (OutputStream os = context.getContentResolver().openOutputStream(uri)) {
                    if (os == null) throw new Exception("No se pudo abrir flujo de escritura");
                    os.write(bytes);
                    os.flush();
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                context.getContentResolver().update(uri, done, null, null);
                return "Descargas/CamLibre/ceshi.ini";
            } catch (Exception e) {
                try { context.getContentResolver().delete(uri, null, null); } catch (Exception ignored) {}
                throw e;
            }
        } else {
            File baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (baseDir == null) {
                throw new Exception("Almacenamiento externo no disponible");
            }
            File dir = new File(baseDir, "CamLibre");
            if (!dir.exists() && !dir.mkdirs()) {
                throw new Exception("No se pudo crear la carpeta CamLibre");
            }
            File out = new File(dir, "ceshi.ini");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(bytes);
                fos.flush();
            }
            return out.getAbsolutePath();
        }
    }
}
