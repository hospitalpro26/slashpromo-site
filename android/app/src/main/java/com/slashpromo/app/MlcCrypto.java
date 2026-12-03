package com.slashpromo.app;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Small platform-independent crypto boundary; every envelope is bound to its purpose. */
final class MlcCrypto {
    static final int ITERATIONS = 600_000;
    private static final byte VERSION = 1;
    private static final int IV_LENGTH = 12;
    private static final SecureRandom RANDOM = new SecureRandom();

    private MlcCrypto() {}

    static byte[] random(int count) {
        byte[] bytes = new byte[count];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    static String supportedKdf() throws GeneralSecurityException {
        try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return "PBKDF2WithHmacSHA256";
        } catch (GeneralSecurityException unavailableOnOlderAndroid) {
            // API 24/25 do not promise the SHA-256 PBKDF2 provider.
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
            return "PBKDF2WithHmacSHA1";
        }
    }

    static byte[] derive(char[] password, byte[] salt, String algorithm, int iterations)
            throws GeneralSecurityException {
        if (salt.length != 32 || iterations != ITERATIONS
                || !("PBKDF2WithHmacSHA256".equals(algorithm)
                || "PBKDF2WithHmacSHA1".equals(algorithm))) {
            throw new GeneralSecurityException("Invalid vault parameters");
        }
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
        try {
            return SecretKeyFactory.getInstance(algorithm).generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    static byte[] encrypt(byte[] plain, SecretKey key, String purpose)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        // Let AndroidKeyStore generate a fresh IV for its randomized encryption policy.
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] iv = cipher.getIV();
        if (iv.length != IV_LENGTH) throw new GeneralSecurityException("Invalid IV");
        cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
        byte[] encrypted = cipher.doFinal(plain);
        byte[] envelope = new byte[1 + IV_LENGTH + encrypted.length];
        envelope[0] = VERSION;
        System.arraycopy(iv, 0, envelope, 1, IV_LENGTH);
        System.arraycopy(encrypted, 0, envelope, 1 + IV_LENGTH, encrypted.length);
        return envelope;
    }

    static byte[] decrypt(byte[] envelope, SecretKey key, String purpose)
            throws GeneralSecurityException {
        if (envelope.length < 1 + IV_LENGTH + 16 || envelope[0] != VERSION) {
            throw new GeneralSecurityException("Invalid encrypted record");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key,
                new GCMParameterSpec(128, envelope, 1, IV_LENGTH));
        cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
        return cipher.doFinal(envelope, 1 + IV_LENGTH, envelope.length - 1 - IV_LENGTH);
    }

    static SecretKey aes(byte[] key) { return new SecretKeySpec(key, "AES"); }

    static void wipe(byte[] bytes) { if (bytes != null) Arrays.fill(bytes, (byte) 0); }
    static void wipe(char[] chars) { if (chars != null) Arrays.fill(chars, '\0'); }

    static String hex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        char[] alphabet = "0123456789abcdef".toCharArray();
        for (int i = 0; i < bytes.length; i++) {
            out[i * 2] = alphabet[(bytes[i] & 255) >>> 4];
            out[i * 2 + 1] = alphabet[bytes[i] & 15];
        }
        return new String(out);
    }

    static byte[] unhex(String value, int expectedLength) throws GeneralSecurityException {
        if (value.length() != expectedLength * 2 || !value.matches("[a-f0-9]+")) {
            throw new GeneralSecurityException("Invalid encrypted metadata");
        }
        byte[] bytes = new byte[expectedLength];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        }
        return bytes;
    }
}
