package com.barabar.security;

import com.barabar.common.error.ApiException;
import com.barabar.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

/**
 * Cross-site request protection for the two endpoints that act on the refresh cookie.
 * A request must carry the custom {@code X-Requested-With} header (a plain cross-site form
 * cannot add one), and if the browser sent an {@code Origin} it must be our own app.
 * This is in addition to the cookie being {@code SameSite=Strict}.
 */
@Component
public class OriginGuard {

    private final String appOrigin;

    public OriginGuard(AppProperties properties) {
        this.appOrigin = properties.appOrigin();
    }

    public void check(HttpServletRequest request) {
        if (!"XMLHttpRequest".equals(request.getHeader("X-Requested-With"))) {
            throw ApiException.forbidden();
        }
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin != null && !origin.equalsIgnoreCase(appOrigin)) {
            throw ApiException.forbidden();
        }
    }
}
