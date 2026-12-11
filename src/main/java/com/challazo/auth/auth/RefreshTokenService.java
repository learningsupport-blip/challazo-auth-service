package com.challazo.auth.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.common.AppException;
import com.challazo.auth.security.JwtProperties;

/**
 * Random 256-bit refresh tokens, stored as SHA-256 hashes. Each refresh revokes the token
 * used and issues a new one. Using a revoked token again revokes all of that user's tokens,
 * since the token was probably copied.
 */
@Service
@Transactional(noRollbackFor = AppException.class)
public class RefreshTokenService {

    private final RefreshTokenRepository tokens;
    private final JwtProperties props;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public RefreshTokenService(RefreshTokenRepository tokens, JwtProperties props, Clock clock) {
        this.tokens = tokens;
        this.props = props;
        this.clock = clock;
    }

    /** A new token and its row. */
    public record Issued(String value, RefreshToken token) {
    }

    public Issued issue(UUID userId, String userAgent) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        RefreshToken token = new RefreshToken(userId, hash(value), clock.instant().plus(props.refreshTokenTtl()),
                truncate(userAgent));
        return new Issued(value, tokens.save(token));
    }

    /** Revokes the token and returns a new one for the same user. 401 INVALID_REFRESH_TOKEN if unusable. */
    public Issued rotate(String value, String userAgent) {
        RefreshToken current = findUsable(value);
        Issued next = issue(current.getUserId(), userAgent);
        current.revoke(clock.instant(), next.token().getId());
        return next;
    }

    /** The user of a usable token, or 401 INVALID_REFRESH_TOKEN. */
    public RefreshToken findUsable(String value) {
        if (value == null || value.isBlank()) {
            throw invalid();
        }
        RefreshToken token = tokens.findByTokenHash(hash(value)).orElseThrow(RefreshTokenService::invalid);
        Instant now = clock.instant();
        if (token.getRevokedAt() != null) {
            tokens.revokeAllForUser(token.getUserId(), now);
            throw invalid();
        }
        if (!token.isUsable(now)) {
            throw invalid();
        }
        return token;
    }

    /** Logout: revoke this token if it exists. */
    public void revoke(String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        tokens.findByTokenHash(hash(value))
                .filter(t -> t.getRevokedAt() == null)
                .ifPresent(t -> t.revoke(clock.instant(), null));
    }

    public void revokeAll(UUID userId) {
        tokens.revokeAllForUser(userId, clock.instant());
    }

    static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String truncate(String userAgent) {
        return userAgent == null || userAgent.length() <= 500 ? userAgent : userAgent.substring(0, 500);
    }

    private static AppException invalid() {
        return new AppException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN",
                "Session expired. Please log in again.");
    }
}
