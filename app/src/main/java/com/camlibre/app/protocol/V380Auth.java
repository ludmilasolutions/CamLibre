package com.camlibre.app.protocol;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * Implements the Macrovideo / V380 double AES-128-ECB password obfuscation.
 *
 * Output layout: [16-byte random ASCII key] + [N * 16-byte double-AES encrypted password]
 * - First pass: AES-128-ECB with static key "macrovideo+*#!^@"
 * - Second pass: AES-128-ECB with the generated 16-byte random key
 */
public final class V380Auth {
    private static final String STATIC_KEY = "macrovideo+*#!^@";
    private static final String PRINTABLE_CHARS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz1234567890!@#$%^&*()_+-=";
    private static final SecureRandom RANDOM = new SecureRandom();

    private V380Auth() {}

    public static byte[] encryptPasswordClassic(String password) throws Exception {
        return encryptPassword(password, 1);
    }

    public static byte[] encryptPasswordExtended(String password) throws Exception {
        return encryptPassword(password, 3);
    }

    public static byte[] encryptPassword(String password, int minBlocks) throws Exception {
        String safePwd = password == null ? "" : password;
        byte[] pwdBytes = safePwd.getBytes(StandardCharsets.UTF_8);

        int requiredBlocks = (pwdBytes.length / 16) + 1;
        int blocks = Math.max(minBlocks, requiredBlocks);
        byte[] padded = new byte[blocks * 16];
        System.arraycopy(pwdBytes, 0, padded, 0, Math.min(pwdBytes.length, padded.length));

        byte[] randomKey = generateRandomKey(16);
        byte[] staticKeyBytes = STATIC_KEY.getBytes(StandardCharsets.US_ASCII);

        byte[] pass1 = aesEcbEncrypt(padded, staticKeyBytes);
        byte[] pass2 = aesEcbEncrypt(pass1, randomKey);

        byte[] output = new byte[16 + pass2.length];
        System.arraycopy(randomKey, 0, output, 0, 16);
        System.arraycopy(pass2, 0, output, 16, pass2.length);
        return output;
    }

    static byte[] generateRandomKey(int len) {
        byte[] key = new byte[len];
        int n = PRINTABLE_CHARS.length();
        for (int i = 0; i < len; i++) {
            key[i] = (byte) PRINTABLE_CHARS.charAt(RANDOM.nextInt(n));
        }
        return key;
    }

    static byte[] aesEcbEncrypt(byte[] data, byte[] key16) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
        SecretKeySpec spec = new SecretKeySpec(Arrays.copyOf(key16, 16), "AES");
        cipher.init(Cipher.ENCRYPT_MODE, spec);
        return cipher.doFinal(data);
    }
}
