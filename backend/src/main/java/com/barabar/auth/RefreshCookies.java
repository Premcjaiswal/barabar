package com.barabar.auth;

import com.barabar.config.AppProperties;
import java.time.Duration;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Builds the refresh cookie the same way wherever it is set or cleared: HttpOnly, SameSite=Strict,
 * and sent only to the auth endpoints, never with ordinary API calls.
 */
@Component
public class RefreshCookies {

    public static final String NAME = "barabar_refresh";
    private static final String PATH = "/api/v1/auth";

    private final AppProperties properties;

    public RefreshCookies(AppProperties properties) {
        this.properties = properties;
    }

    public ResponseCookie holding(String refreshToken) {
        return cookie(refreshToken, properties.auth().refreshTokenTtl());
    }

    /** Tells the browser to forget the cookie. */
    public ResponseCookie cleared() {
        return cookie("", Duration.ZERO);
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(properties.auth().cookieSecure())
                .sameSite("Strict")
                .path(PATH)
                .maxAge(maxAge)
                .build();
    }
}
