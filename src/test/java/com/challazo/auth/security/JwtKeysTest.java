package com.challazo.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class JwtKeysTest {

    private static JwtProperties props(String privateKey, String publicKey, String kid, boolean dev) {
        return new JwtProperties("test", privateKey, publicKey, kid, Duration.ofMinutes(15), Duration.ofDays(7), dev);
    }

    private static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n" + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(der)
                + "\n-----END " + type + "-----\n";
    }

    private static KeyPair pair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    @Test
    void failsWithoutKeysUnlessDevKeysAreOn() {
        assertThatThrownBy(() -> JwtKeys.from(props("", "", "", false)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_PRIVATE_KEY, JWT_PUBLIC_KEY and JWT_KEY_ID must be set");
        assertThat(JwtKeys.from(props("", "", "", true)).keyId()).startsWith("dev-");
    }

    @Test
    void readsPemKeysWithEscapedNewlines() throws Exception {
        KeyPair pair = pair();
        String privatePem = pem("PRIVATE KEY", pair.getPrivate().getEncoded()).replace("\n", "\\n");
        String publicPem = pem("PUBLIC KEY", pair.getPublic().getEncoded());
        JwtKeys keys = JwtKeys.from(props(privatePem, publicPem, "key-1", false));
        assertThat(keys.keyId()).isEqualTo("key-1");
        assertThat(keys.publicKey()).isEqualTo(pair.getPublic());
        assertThat(keys.jwks()).containsKey("keys");
    }

    @Test
    void rejectsMismatchedOrBrokenKeys() throws Exception {
        String privatePem = pem("PRIVATE KEY", pair().getPrivate().getEncoded());
        String otherPublic = pem("PUBLIC KEY", pair().getPublic().getEncoded());
        assertThatThrownBy(() -> JwtKeys.from(props(privatePem, otherPublic, "k", false)))
                .hasMessageContaining("does not match");
        assertThatThrownBy(() -> JwtKeys.from(props("garbage", otherPublic, "k", false)))
                .hasMessageContaining("not valid RSA PEM keys");
        assertThatThrownBy(() -> JwtKeys.from(props(privatePem, otherPublic, "", false)))
                .hasMessageContaining("must be set");
    }
}
