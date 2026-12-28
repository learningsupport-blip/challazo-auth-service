package com.challazo.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

/** Firebase's modified scrypt, checked against the sample in github.com/firebase/scrypt (README). */
class FirebaseScryptTest {

    // "Sample Password hash parameters from Firebase Console".
    static final String SIGNER_KEY =
            "jxspr8Ki0RYycVU8zykbdLGjFQ3McFUH0uiiTvC8pVMXAn210wjLNmdZJzxUECKbm0QsEmYUSDzZvpjeJ9WmXA==";
    static final String SALT_SEPARATOR = "Bw==";
    static final int ROUNDS = 8;
    static final int MEM_COST = 14;

    // "Using the utility": the exported account's salt, its password and the expected output.
    static final String SALT = "42xEC+ixf3L2lw==";
    static final String PASSWORD = "user1password";
    static final String HASH =
            "lSrfV15cpx95/sZS2W9c9Kp6i/LVgQNDNC/qzrCnh1SAyZvqmZqAjTdn3aoItz+VHjoZilo78198JAdRuid5lQ==";

    static FirebaseScrypt sample() {
        return new FirebaseScrypt(new FirebaseHashProperties(SIGNER_KEY, SALT_SEPARATOR, ROUNDS, MEM_COST));
    }

    @Test
    void givesFirebasesSampleHash() {
        Base64.Decoder b64 = Base64.getDecoder();
        byte[] hash = FirebaseScrypt.hash(PASSWORD.getBytes(StandardCharsets.UTF_8), b64.decode(SALT),
                b64.decode(SALT_SEPARATOR), b64.decode(SIGNER_KEY), ROUNDS, MEM_COST);
        assertThat(Base64.getEncoder().encodeToString(hash)).isEqualTo(HASH);
    }

    @Test
    void matchesOnlyTheRightPassword() {
        FirebaseScrypt firebase = sample();
        assertThat(firebase.isConfigured()).isTrue();
        assertThat(firebase.matches(PASSWORD, HASH, SALT)).isTrue();
        assertThat(firebase.matches("user1password ", HASH, SALT)).isFalse();
        assertThat(firebase.matches("User1password", HASH, SALT)).isFalse();
        assertThat(firebase.matches("", HASH, SALT)).isFalse();
        assertThat(firebase.matches(null, HASH, SALT)).isFalse();
        // Another salt, or a hash or salt that isn't base64.
        assertThat(firebase.matches(PASSWORD, HASH, "AAAAAAAAAAAAAA==")).isFalse();
        assertThat(firebase.matches(PASSWORD, "not base64!", SALT)).isFalse();
        assertThat(firebase.matches(PASSWORD, HASH, null)).isFalse();
    }

    @Test
    void acceptsUrlSafeBase64() {
        String urlSafeHash = HASH.replace('+', '-').replace('/', '_');
        String urlSafeSalt = SALT.replace('+', '-').replace('/', '_');
        assertThat(sample().matches(PASSWORD, urlSafeHash, urlSafeSalt)).isTrue();
    }

    @Test
    void offWithoutSettings() {
        FirebaseScrypt off = new FirebaseScrypt(new FirebaseHashProperties("", null, null, null));
        assertThat(off.isConfigured()).isFalse();
        assertThat(off.matches(PASSWORD, HASH, SALT)).isFalse();
    }

    @Test
    void allFourOrNone() {
        assertThatThrownBy(() -> new FirebaseScrypt(new FirebaseHashProperties(SIGNER_KEY, null, ROUNDS, MEM_COST)))
                .hasMessageContaining("all four");
        assertThatThrownBy(() -> new FirebaseScrypt(new FirebaseHashProperties(SIGNER_KEY, SALT_SEPARATOR, 9, MEM_COST)))
                .hasMessageContaining("FIREBASE_HASH_ROUNDS");
        assertThatThrownBy(() -> new FirebaseScrypt(new FirebaseHashProperties(SIGNER_KEY, SALT_SEPARATOR, ROUNDS, 15)))
                .hasMessageContaining("FIREBASE_HASH_MEM_COST");
        assertThatThrownBy(() -> new FirebaseScrypt(new FirebaseHashProperties("%%%", SALT_SEPARATOR, ROUNDS, MEM_COST)))
                .hasMessage("FIREBASE_HASH_SIGNER_KEY is not valid base64");
    }

    @Test
    void neverPrintsTheSecrets() {
        String text = new FirebaseHashProperties(SIGNER_KEY, SALT_SEPARATOR, ROUNDS, MEM_COST).toString();
        assertThat(text).doesNotContain(SIGNER_KEY).doesNotContain(SALT_SEPARATOR).contains("***");
    }
}
