package com.challazo.auth.settings;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * challazo-backend's _hash_with_salt: PBKDF2-HMAC-SHA256 over the UTF-8 password, with the salt
 * string's UTF-8 bytes (the hex text itself, not decoded), as a lowercase hex digest.
 * Python's default length is 32 bytes (64 hex characters); a stored digest of another length is
 * checked at its own length.
 */
final class LegacyProfilePasswordHash {

    private LegacyProfilePasswordHash() {
    }

    static boolean matches(String password, String salt, int iterations, String expectedHex) {
        if (password == null || salt == null || expectedHex == null || iterations < 1
                || expectedHex.isEmpty() || expectedHex.length() % 2 != 0) {
            return false;
        }
        String candidate = hash(password, salt, iterations, expectedHex.length() / 2);
        return MessageDigest.isEqual(candidate.getBytes(StandardCharsets.US_ASCII),
                expectedHex.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
    }

    /** PBKDF2-HMAC-SHA256 as hex. Written out so any password bytes work, as in Python's hashlib. */
    static String hash(String password, String salt, int iterations, int length) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(password.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] saltBytes = salt.getBytes(StandardCharsets.UTF_8);
            byte[] out = new byte[length];
            int blocks = (length + 31) / 32;
            for (int block = 1; block <= blocks; block++) {
                mac.update(saltBytes);
                mac.update(new byte[] {(byte) (block >>> 24), (byte) (block >>> 16), (byte) (block >>> 8),
                        (byte) block});
                byte[] u = mac.doFinal();
                byte[] t = u.clone();
                for (int i = 1; i < iterations; i++) {
                    u = mac.doFinal(u);
                    for (int j = 0; j < t.length; j++) {
                        t[j] ^= u[j];
                    }
                }
                int offset = (block - 1) * 32;
                System.arraycopy(t, 0, out, offset, Math.min(32, length - offset));
            }
            return HexFormat.of().formatHex(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}
