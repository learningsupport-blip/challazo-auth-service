package com.challazo.auth.security;

import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.stereotype.Service;

import com.challazo.auth.access.AccessLookup;
import com.challazo.auth.user.User;

/** Signs RS256 access tokens. */
@Service
public class TokenService {

    private final JwtKeys keys;
    private final JwtProperties props;
    private final AccessLookup access;
    private final Clock clock;
    private final RSASSASigner signer;

    public TokenService(JwtKeys keys, JwtProperties props, AccessLookup access, Clock clock) {
        this.keys = keys;
        this.props = props;
        this.access = access;
        this.clock = clock;
        this.signer = new RSASSASigner(keys.privateKey());
    }

    public record AccessToken(String value, long expiresIn) {
    }

    /**
     * Claims: sub (user id), role, permissions, product_id, product_category,
     * university_id, batch_id, profile_completed, legacy_uid (migrated users), plus iss, iat, exp and jti.
     * Empty claims are left out.
     */
    public AccessToken issue(User user) {
        Instant now = clock.instant();
        Instant expires = now.plus(props.accessTokenTtl());
        List<String> permissions = access.permissionsFor(user);
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(props.issuer())
                .subject(user.getId().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expires))
                .jwtID(UUID.randomUUID().toString())
                .claim(TokenClaims.ROLE, user.getRole().value())
                .claim(TokenClaims.PERMISSIONS, permissions)
                .claim(TokenClaims.PRODUCT_ID, user.getProduct() == null ? null : user.getProduct().getId().toString())
                .claim(TokenClaims.PRODUCT_CATEGORY,
                        user.getProduct() == null ? null : user.getProduct().getCategory().name())
                .claim(TokenClaims.UNIVERSITY_ID,
                        user.getUniversity() == null ? null : user.getUniversity().getId().toString())
                .claim(TokenClaims.BATCH_ID, user.getBatch() == null ? null : user.getBatch().getId().toString())
                .claim(TokenClaims.PROFILE_COMPLETED, user.isProfileCompleted())
                .claim(TokenClaims.LEGACY_UID, user.getLegacyUid())
                .build();
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID(keys.keyId())
                .type(JOSEObjectType.JWT)
                .build();
        SignedJWT jwt = new SignedJWT(header, claims);
        try {
            jwt.sign(signer);
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not sign access token", e);
        }
        return new AccessToken(jwt.serialize(), props.accessTokenTtl().toSeconds());
    }
}
