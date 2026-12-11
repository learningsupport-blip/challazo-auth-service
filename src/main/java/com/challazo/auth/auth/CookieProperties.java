package com.challazo.auth.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** app.cookie.*: flags for the refresh token cookie. */
@ConfigurationProperties("app.cookie")
public record CookieProperties(boolean secure, String sameSite) {
}
