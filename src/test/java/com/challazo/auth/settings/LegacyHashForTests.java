package com.challazo.auth.settings;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/**
 * Makes challazo-backend style hashes for tests with the JDK's own PBKDF2, a second
 * implementation next to LegacyProfilePasswordHash. ASCII salts only (PBEKeySpec takes the
 * salt as bytes and the password as chars).
 */
public final class LegacyHashForTests {

    private LegacyHashForTests() {
    }

    public static String hash(String password, String salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt.getBytes(StandardCharsets.UTF_8),
                    iterations, 256);
            byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return HexFormat.of().formatHex(key);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}