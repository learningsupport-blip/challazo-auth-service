package com.challazo.auth.settings;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The PBKDF2 check matches challazo-backend's _hash_with_salt (Python's hashlib). */
class LegacyProfilePasswordHashTest {

    /** hashlib.pbkdf2_hmac("sha256", b"Legacy@99", b"0123456789abcdef0123456789abcdef", 120000).hex() */
    static final String PYTHON = "c257c51a5143f8a8c1119a872b9621a32b6baef777c212a021c2c00f3251101d";
    static final String SALT = "0123456789abcdef0123456789abcdef";

    @Test
    void matchesPythonHashlib() {
        assertThat(LegacyProfilePasswordHash.hash("Legacy@99", SALT, 120_000, 32)).isEqualTo(PYTHON);
        assertThat(LegacyProfilePasswordHash.matches("Legacy@99", SALT, 120_000, PYTHON)).isTrue();
        assertThat(LegacyProfilePasswordHash.matches("Legacy@99", SALT, 120_000, PYTHON.toUpperCase())).isTrue();
    }

    @Test
    void matchesRfc7914() {
        // RFC 7914 section 11: P="passwd", S="salt", c=1, dkLen=64.
        assertThat(LegacyProfilePasswordHash.hash("passwd", "salt", 1, 64)).isEqualTo(
                "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc"
                        + "49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783");
    }

    @Test
    void agreesWithTheJdk() {
        assertThat(LegacyProfilePasswordHash.hash("Some pass 1", "abc123", 500, 32))
                .isEqualTo(LegacyHashForTests.hash("Some pass 1", "abc123", 500));
    }

    @Test
    void refusesWrongInput() {
        assertThat(LegacyProfilePasswordHash.matches("Legacy@98", SALT, 120_000, PYTHON)).isFalse();
        assertThat(LegacyProfilePasswordHash.matches("Legacy@99", SALT + "0", 120_000, PYTHON)).isFalse();
        assertThat(LegacyProfilePasswordHash.matches("Legacy@99", SALT, 119_999, PYTHON)).isFalse();
        assertThat(LegacyProfilePasswordHash.matches("Legacy@99", SALT, 120_000, "abc")).isFalse();
        assertThat(LegacyProfilePasswordHash.matches("Legacy@99", SALT, 0, PYTHON)).isFalse();
        assertThat(LegacyProfilePasswordHash.matches(null, SALT, 120_000, PYTHON)).isFalse();
    }
}