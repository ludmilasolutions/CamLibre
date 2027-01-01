package com.camlibre.app.security;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Authenticated AES-256-GCM credential encryption backed by Android Keystore.
 *
 * Ciphertext format: "v2:" + Base64(12-byte IV || ciphertext || 16-byte GCM auth tag)
 * Supports injectable KeyProvider so encryption, decryption, tamper detection, and
 * Keystore failure paths can be unit-tested cleanly on the JVM.
 */
public class SecureCredentialCipher {

    public static final String PREFIX_V2 = "v2:";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "camlibre_cred_aes256_gcm_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    public static class CredentialCryptoException extends Exception {
        public CredentialCryptoException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public interface KeyProvider {
        SecretKey getOrCreateKey() throws Exception;
    }

    public static class AndroidKeyStoreKeyProvider implements KeyProvider {
        @Override
        public SecretKey getOrCreateKey() throws Exception {
            KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
            ks.load(null);
            KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            }
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
            )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build();
            kg.init(spec);
            return kg.generateKey();
        }
    }

    private final KeyProvider keyProvider;
    private final boolean softwareIvGeneration;
    private final SecureRandom secureRandom = new SecureRandom();

    public SecureCredentialCipher() {
        this(new AndroidKeyStoreKeyProvider(), false);
    }

    public SecureCredentialCipher(KeyProvider keyProvider, boolean softwareIvGeneration) {
        this.keyProvider = keyProvider;
        this.softwareIvGeneration = softwareIvGeneration;
    }

    public String encrypt(String plaintext) throws CredentialCryptoException {
        if (plaintext == null || plaintext.isEmpty()) {
            return "";
        }
        try {
            SecretKey key = keyProvider.getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            byte[] iv;
            if (softwareIvGeneration) {
                iv = new byte[IV_LENGTH];
                secureRandom.nextBytes(iv);
                cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            } else {
                // AndroidKeyStore with setRandomizedEncryptionRequired(true) generates a hardware-backed IV
                cipher.init(Cipher.ENCRYPT_MODE, key);
                iv = cipher.getIV();
                if (iv == null || iv.length != IV_LENGTH) {
                    throw new IllegalStateException("Keystore returned invalid IV length");
                }
            }
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[IV_LENGTH + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, IV_LENGTH);
            System.arraycopy(ciphertext, 0, combined, IV_LENGTH, ciphertext.length);
            return PREFIX_V2 + Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new CredentialCryptoException("No se pudo cifrar la credencial con Keystore", e);
        }
    }

    public String decrypt(String encoded) throws CredentialCryptoException {
        if (encoded == null || encoded.isEmpty()) {
            return "";
        }
        if (!encoded.startsWith(PREFIX_V2)) {
            throw new CredentialCryptoException("Formato de credencial cifrada no reconocido", null);
        }
        try {
            byte[] combined = Base64.getDecoder().decode(encoded.substring(PREFIX_V2.length()));
            if (combined.length <= IV_LENGTH + (TAG_BITS / 8)) {
                throw new IllegalArgumentException("Payload cifrado truncado");
            }
            byte[] iv = new byte[IV_LENGTH];
            System.arraycopy(combined, 0, iv, 0, IV_LENGTH);
            byte[] ciphertext = new byte[combined.length - IV_LENGTH];
            System.arraycopy(combined, IV_LENGTH, ciphertext, 0, ciphertext.length);

            SecretKey key = keyProvider.getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plain = cipher.doFinal(ciphertext);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new CredentialCryptoException("No se pudo descifrar la credencial con Keystore", e);
        }
    }

    public static boolean isEncryptedValue(String value) {
        return value != null && value.startsWith(PREFIX_V2);
    }
}
