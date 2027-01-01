package com.camlibre.app.remote;

import com.camlibre.app.model.CameraProfile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypted, Versioned Local Configuration Export & Import Manager (Mission 06 — Section 7.4).
 *
 * Security guarantees:
 * - Uses standard PBKDF2WithHmacSHA256 (100,000 iterations, 16-byte random salt) + AES-256-GCM
 *   (12-byte random IV, 128-bit authentication tag) via Java standard JCA (zero external libraries).
 * - NEVER writes plaintext credentials to the exported file.
 * - NEVER includes private video recordings or thumbnails in configuration backups.
 * - Detects tampered payloads or wrong passwords deterministically via GCM authentication tag.
 * - Deduplicates imported camera IDs and requires explicit confirmation before overwriting existing profiles.
 */
public final class EncryptedConfigBackupManager {

    public static final int FORMAT_VERSION = 1;
    private static final int PBKDF2_ITERATIONS = 100_000;
    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    public static final class ImportPlan {
        public final int formatVersion;
        public final List<CameraProfile> newProfiles;
        public final List<CameraProfile> conflictingProfiles;
        public final int duplicateSkippedInFile;

        public ImportPlan(int formatVersion, List<CameraProfile> newProfiles,
                          List<CameraProfile> conflictingProfiles, int duplicateSkippedInFile) {
            this.formatVersion = formatVersion;
            this.newProfiles = newProfiles;
            this.conflictingProfiles = conflictingProfiles;
            this.duplicateSkippedInFile = duplicateSkippedInFile;
        }
    }

    /**
     * Exports camera profiles into an authenticated AES-256-GCM JSON envelope encrypted with {@code passphrase}.
     * Passphrase must be >= 8 characters. Private recordings are NEVER included.
     */
    public static String exportEncryptedConfig(List<CameraProfile> profiles,
                                               char[] passphrase,
                                               boolean includeEncryptedCredentials) throws Exception {
        if (passphrase == null || passphrase.length < 8) {
            throw new IllegalArgumentException("La contraseña de respaldo debe tener al menos 8 caracteres");
        }
        JSONArray arr = new JSONArray();
        if (profiles != null) {
            for (CameraProfile p : profiles) {
                if (p == null) continue;
                JSONObject o = new JSONObject();
                o.put("id", p.id != null ? p.id : "");
                o.put("name", p.name != null ? p.name : "");
                o.put("protocol", p.protocol != null ? p.protocol : CameraProfile.PROTO_RTSP);
                o.put("ip", p.ip != null ? p.ip : "");
                o.put("port", p.port);
                o.put("deviceId", p.deviceId != null ? p.deviceId : "");
                o.put("streamUrl", p.streamUrl != null ? p.streamUrl : "");
                o.put("secondaryStreamUrl", p.secondaryStreamUrl != null ? p.secondaryStreamUrl : "");
                o.put("onvifEndpoint", p.onvifEndpoint != null ? p.onvifEndpoint : "");
                o.put("hdQuality", p.hdQuality);
                o.put("favorite", p.favorite);
                o.put("location", p.location != null ? p.location : "");
                if (includeEncryptedCredentials) {
                    o.put("username", p.username != null ? p.username : "");
                    o.put("password", p.password != null ? p.password : "");
                }
                arr.put(o);
            }
        }
        JSONObject inner = new JSONObject();
        inner.put("formatVersion", FORMAT_VERSION);
        inner.put("includesCredentials", includeEncryptedCredentials);
        inner.put("cameras", arr);

        byte[] plainBytes = inner.toString().getBytes(StandardCharsets.UTF_8);
        SecureRandom rng = new SecureRandom();
        byte[] salt = new byte[SALT_BYTES];
        byte[] iv = new byte[IV_BYTES];
        rng.nextBytes(salt);
        rng.nextBytes(iv);

        SecretKeySpec key = deriveAes256Key(passphrase, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
        byte[] cipherBytes = cipher.doFinal(plainBytes);

        JSONObject envelope = new JSONObject();
        envelope.put("app", "CamLibre");
        envelope.put("formatVersion", FORMAT_VERSION);
        envelope.put("kdf", "PBKDF2WithHmacSHA256");
        envelope.put("iterations", PBKDF2_ITERATIONS);
        envelope.put("cipher", "AES-256-GCM");
        envelope.put("salt", Base64.getEncoder().encodeToString(salt));
        envelope.put("iv", Base64.getEncoder().encodeToString(iv));
        envelope.put("ciphertext", Base64.getEncoder().encodeToString(cipherBytes));
        return envelope.toString();
    }

    /**
     * Decrypts, authenticates, validates, and builds a non-destructive ImportPlan against existing camera IDs.
     * Throws an exception immediately on wrong password, tampered ciphertext, or invalid schema.
     */
    public static ImportPlan decryptAndPlanImport(String encryptedEnvelopeJson,
                                                  char[] passphrase,
                                                  Set<String> existingCameraIds) throws Exception {
        if (encryptedEnvelopeJson == null || encryptedEnvelopeJson.trim().isEmpty()) {
            throw new IllegalArgumentException("Archivo de respaldo vacío");
        }
        if (passphrase == null || passphrase.length == 0) {
            throw new IllegalArgumentException("Ingresá la contraseña del respaldo");
        }
        JSONObject env = new JSONObject(encryptedEnvelopeJson);
        int ver = env.optInt("formatVersion", 0);
        if (ver != FORMAT_VERSION) {
            throw new IllegalArgumentException("Versión de respaldo no soportada: " + ver);
        }
        byte[] salt = Base64.getDecoder().decode(env.getString("salt"));
        byte[] iv = Base64.getDecoder().decode(env.getString("iv"));
        byte[] ct = Base64.getDecoder().decode(env.getString("ciphertext"));

        SecretKeySpec key = deriveAes256Key(passphrase, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
        byte[] plainBytes = cipher.doFinal(ct);

        JSONObject inner = new JSONObject(new String(plainBytes, StandardCharsets.UTF_8));
        JSONArray arr = inner.optJSONArray("cameras");
        List<CameraProfile> newList = new ArrayList<>();
        List<CameraProfile> conflicts = new ArrayList<>();
        Set<String> seenInFile = new HashSet<>();
        int dupSkipped = 0;

        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                CameraProfile p = new CameraProfile();
                String id = o.optString("id", "");
                if (!id.isEmpty()) p.id = id;
                if (!seenInFile.add(p.id)) {
                    dupSkipped++;
                    continue;
                }
                p.name = o.optString("name", "Cámara importada");
                p.protocol = o.optString("protocol", CameraProfile.PROTO_RTSP);
                p.ip = o.optString("ip", "");
                p.port = o.optInt("port", 554);
                p.deviceId = o.optString("deviceId", "");
                p.streamUrl = o.optString("streamUrl", "");
                p.secondaryStreamUrl = o.optString("secondaryStreamUrl", "");
                p.onvifEndpoint = o.optString("onvifEndpoint", "");
                p.hdQuality = o.optBoolean("hdQuality", true);
                p.favorite = o.optBoolean("favorite", false);
                p.location = o.optString("location", "");
                p.username = o.optString("username", "");
                p.password = o.optString("password", "");

                if (existingCameraIds != null && existingCameraIds.contains(p.id)) {
                    conflicts.add(p);
                } else {
                    newList.add(p);
                }
            }
        }
        return new ImportPlan(ver, newList, conflicts, dupSkipped);
    }

    private static SecretKeySpec deriveAes256Key(char[] passphrase, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(passphrase, salt, PBKDF2_ITERATIONS, 256);
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] keyBytes = skf.generateSecret(spec).getEncoded();
            return new SecretKeySpec(keyBytes, "AES");
        } finally {
            spec.clearPassword();
        }
    }
}
