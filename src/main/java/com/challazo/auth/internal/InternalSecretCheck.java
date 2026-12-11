package com.challazo.auth.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.challazo.auth.common.AppException;

/** Checks the X-Internal-Secret header against INTERNAL_API_SECRET. */
@Component
public class InternalSecretCheck {

    public static final String HEADER = "X-Internal-Secret";

    private final byte[] secret;

    public InternalSecretCheck(@Value("${app.internal.secret:}") String secret) {
        this.secret = secret == null ? new byte[0] : secret.strip().getBytes(StandardCharsets.UTF_8);
    }

    /** 503 INTERNAL_API_DISABLED when no secret is set; 401 INVALID_INTERNAL_SECRET when it doesn't match. */
    public void check(String provided) {
        if (secret.length == 0) {
            throw new AppException(HttpStatus.SERVICE_UNAVAILABLE, "INTERNAL_API_DISABLED",
                    "The internal API is not configured");
        }
        byte[] given = provided == null ? new byte[0] : provided.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(secret, given)) {
            throw new AppException(HttpStatus.UNAUTHORIZED, "INVALID_INTERNAL_SECRET", "Invalid internal secret");
        }
    }
}
