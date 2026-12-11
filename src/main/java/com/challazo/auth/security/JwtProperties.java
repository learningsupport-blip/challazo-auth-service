package com.challazo.auth.security;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** app.jwt.* settings. */
@ConfigurationProperties("app.jwt")
public record JwtProperties(
        String issuer,
        String privateKey,
        String publicKey,
        String keyId,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        boolean generateDevKeys) {
}
