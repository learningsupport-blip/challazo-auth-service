package com.challazo.auth.auth;

import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import com.challazo.auth.security.JwtProperties;

/** The httpOnly refresh_token cookie, sent only to /auth. */
@Component
@EnableConfigurationProperties(CookieProperties.class)
public class AuthCookies {

    public static final String REFRESH_COOKIE = "refresh_token";
    static final String PATH = "/auth";

    private final CookieProperties cookie;
    private final JwtProperties jwt;

    public AuthCookies(CookieProperties cookie, JwtProperties jwt) {
        this.cookie = cookie;
        this.jwt = jwt;
    }

    public ResponseCookie refresh(String value) {
        return build(value, jwt.refreshTokenTtl());
    }

    public ResponseCookie clear() {
        return build("", Duration.ZERO);
    }

    private ResponseCookie build(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(cookie.secure())
                .sameSite(cookie.sameSite())
                .path(PATH)
                .maxAge(maxAge)
                .build();
    }
}
