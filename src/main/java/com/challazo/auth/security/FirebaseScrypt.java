package com.challazo.auth.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Optional;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.bouncycastle.crypto.generators.SCrypt;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Firebase Authentication's modified scrypt (github.com/firebase/scrypt):
 * <ol>
 *   <li>key = scrypt(password, salt + salt separator, N = 2^mem_cost, r = rounds, p = 1), first 32 bytes</li>
 *   <li>hash = AES-256-CTR(key, IV of 16 zero bytes) applied to the signer key</li>
 * </ol>
 * The stored hash, the salt and both parameters are base64. Nothing here logs or returns them.
 */
@Component
@EnableConfigurationProperties(FirebaseHashProperties.class)
public class FirebaseScrypt {

    private static final int KEY_LENGTH = 32;

    private final byte[] signerKey;
    private final byte[] saltSeparator;
    private final int rounds;
    private final int memCost;

    public FirebaseScrypt(FirebaseHashProperties props) {
        boolean any = present(props.signerKey()) || present(props.saltSeparator())
                || props.rounds() != null || props.memCost() != null;
        boolean all = present(props.signerKey()) && present(props.saltSeparator())
                && props.rounds() != null && props.memCost() != null;
        if (any && !all) {
            throw new IllegalStateException("Set all four of FIREBASE_HASH_SIGNER_KEY, FIREBASE_HASH_SALT_SEPARATOR, "
                    + "FIREBASE_HASH_ROUNDS and FIREBASE_HASH_MEM_COST, or none of them");
        }
        if (!all) {
            signerKey = null;
            saltSeparator = null;
            rounds = 0;
            memCost = 0;
            return;
        }
        // Firebase allows rounds 1-8 and mem_cost 1-14.
        if (props.rounds() < 1 || props.rounds() > 8) {
            throw new IllegalStateException("FIREBASE_HASH_ROUNDS must be between 1 and 8");
        }
        if (props.memCost() < 1 || props.memCost() > 14) {
            throw new IllegalStateException("FIREBASE_HASH_MEM_COST must be between 1 and 14");
        }
        signerKey = decode(props.signerKey()).orElseThrow(() ->
                new IllegalStateException("FIREBASE_HASH_SIGNER_KEY is not valid base64"));
        saltSeparator = decode(props.saltSeparator()).orElseThrow(() ->
                new IllegalStateException("FIREBASE_HASH_SALT_SEPARATOR is not valid base64"));
        rounds = props.rounds();
        memCost = props.memCost();
    }

    /** Whether the hash parameters are set. Without them no Firebase hash can be checked. */
    public boolean isConfigured() {
        return signerKey != null;
    }

    /** Whether the password gives this base64 hash with this base64 salt. False for bad input. */
    public boolean matches(String password, String hash, String salt) {
        if (!isConfigured() || password == null) {
            return false;
        }
        Optional<byte[]> expected = decode(hash);
        Optional<byte[]> saltBytes = decode(salt);
        if (expected.isEmpty() || saltBytes.isEmpty()) {
            return false;
        }
        byte[] actual = hash(password.getBytes(StandardCharsets.UTF_8), saltBytes.get(), saltSeparator, signerKey,
                rounds, memCost);
        return MessageDigest.isEqual(actual, expected.get());
    }

    static byte[] hash(byte[] password, byte[] salt, byte[] saltSeparator, byte[] signerKey, int rounds, int memCost) {
        byte[] fullSalt = new byte[salt.length + saltSeparator.length];
        System.arraycopy(salt, 0, fullSalt, 0, salt.length);
        System.arraycopy(saltSeparator, 0, fullSalt, salt.length, saltSeparator.length);
        byte[] key = SCrypt.generate(password, fullSalt, 1 << memCost, rounds, 1, KEY_LENGTH);
        try {
            Cipher aes = Cipher.getInstance("AES/CTR/NoPadding");
            aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(new byte[16]));
            return aes.doFinal(signerKey);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-256-CTR is not available", e);
        }
    }

    /** Standard base64 (what Firebase exports), or the URL-safe form. Empty when neither. */
    public static Optional<byte[]> decode(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String trimmed = value.strip();
        try {
            return Optional.of(Base64.getDecoder().decode(trimmed));
        } catch (IllegalArgumentException e) {
            try {
                return Optional.of(Base64.getUrlDecoder().decode(trimmed));
            } catch (IllegalArgumentException again) {
                return Optional.empty();
            }
        }
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
