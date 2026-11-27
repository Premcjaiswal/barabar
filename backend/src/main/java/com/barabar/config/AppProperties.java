package com.barabar.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/** Typed access to everything under {@code barabar.*} in the configuration. Validated at startup. */
@Validated
@ConfigurationProperties("barabar")
public record AppProperties(
        /** Where the web app is served, for example https://barabar.example.com. Used in emails and origin checks. */
        @NotBlank String appOrigin,
        @Valid @NotNull Auth auth,
        @Valid @NotNull Mail mail,
        /** Optional. Left out, nothing is trusted. */
        Security security) {

    public AppProperties {
        security = security == null ? new Security(List.of()) : security;
    }

    public record Security(
            /**
             * The reverse proxies whose X-Forwarded-For header may be believed: IP addresses or
             * CIDR ranges. Empty (the default) means the header is ignored altogether.
             * See com.barabar.security.ClientAddress.
             */
            List<String> trustedProxies) {

        public Security {
            trustedProxies = trustedProxies == null ? List.of() : List.copyOf(trustedProxies);
        }
    }

    public record Auth(
            @NotBlank String jwtSecret,
            @NotNull Duration accessTokenTtl,
            @NotNull Duration refreshTokenTtl,
            boolean cookieSecure,
            @Min(4) @Max(14) int bcryptStrength,
            /** Optional. Google sign-in is off when this is empty. */
            String googleClientId) {

        public boolean googleEnabled() {
            return StringUtils.hasText(googleClientId);
        }
    }

    public record Mail(@NotNull Mode mode, @NotBlank String from) {

        public enum Mode {
            /** Send through the configured SMTP server. */
            SMTP,
            /** Print emails to the log instead of sending them. Development only. */
            LOG
        }
    }
}
