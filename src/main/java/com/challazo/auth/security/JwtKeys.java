package com.challazo.auth.security;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The RS256 key pair that signs access tokens. From JWT_PRIVATE_KEY / JWT_PUBLIC_KEY /
 * JWT_KEY_ID, or a throwaway pair when app.jwt.generate-dev-keys is on (local and tests).
 */
public final class JwtKeys {

    private static final Logger log = LoggerFactory.getLogger(JwtKeys.class);

    private final RSAPublicKey publicKey;
    private final RSAPrivateKey privateKey;
    private final String keyId;

    private JwtKeys(RSAPublicKey publicKey, RSAPrivateKey privateKey, String keyId) {
        this.publicKey = publicKey;
        this.privateKey = privateKey;
        this.keyId = keyId;
    }

    public static JwtKeys from(JwtProperties props) {
        boolean configured = notBlank(props.privateKey()) || notBlank(props.publicKey());
        if (!configured && props.generateDevKeys()) {
            log.warn("Using a generated JWT key pair. Tokens stop working on restart. Never do this in production.");
            KeyPair pair = generate();
            return new JwtKeys((RSAPublicKey) pair.getPublic(), (RSAPrivateKey) pair.getPrivate(),
                    "dev-" + UUID.randomUUID());
        }
        if (!notBlank(props.privateKey()) || !notBlank(props.publicKey()) || !notBlank(props.keyId())) {
            throw new IllegalStateException(
                    "JWT_PRIVATE_KEY, JWT_PUBLIC_KEY and JWT_KEY_ID must be set (PEM keys, RS256)");
        }
        try {
            KeyFactory factory = KeyFactory.getInstance("RSA");
            RSAPrivateKey privateKey = (RSAPrivateKey) factory.generatePrivate(
                    new PKCS8EncodedKeySpec(pemBody(props.privateKey())));
            RSAPublicKey publicKey = (RSAPublicKey) factory.generatePublic(
                    new X509EncodedKeySpec(pemBody(props.publicKey())));
            if (!publicKey.getModulus().equals(privateKey.getModulus())) {
                throw new IllegalStateException("JWT_PUBLIC_KEY does not match JWT_PRIVATE_KEY");
            }
            return new JwtKeys(publicKey, privateKey, props.keyId().strip());
        } catch (NoSuchAlgorithmException | InvalidKeySpecException | IllegalArgumentException e) {
            throw new IllegalStateException("JWT_PRIVATE_KEY / JWT_PUBLIC_KEY are not valid RSA PEM keys", e);
        }
    }

    /** Base64 body of a PEM value. Accepts real newlines or "\n" escapes (handy in env vars). */
    static byte[] pemBody(String pem) {
        String body = pem.replace("\\n", "\n")
                .replaceAll("-----(BEGIN|END) [A-Z ]+-----", "")
                .replaceAll("\\s", "");
        return Base64.getDecoder().decode(body);
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    public RSAPublicKey publicKey() {
        return publicKey;
    }

    public RSAPrivateKey privateKey() {
        return privateKey;
    }

    public String keyId() {
        return keyId;
    }

    /** The public key as a JWKS document, for GET /.well-known/jwks.json. */
    public Map<String, Object> jwks() {
        RSAKey jwk = new RSAKey.Builder(publicKey)
                .keyID(keyId)
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .build();
        return new JWKSet(jwk).toJSONObject(true);
    }
}
