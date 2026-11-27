package com.barabar.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * In production, a setting that is missing stops the application before anything else
 * happens, with a message that names it. Without this, a missing mail setting for example
 * would only show up later, as verification emails that silently never arrive.
 */
@Configuration
@Profile("prod")
public class ProdSettingsCheck {

    /** Must be present and not blank. */
    static final List<String> REQUIRED = List.of(
            "DB_URL", "DB_USER", "DB_PASSWORD", "JWT_SECRET", "APP_ORIGIN", "SMTP_HOST", "SMTP_PORT", "SMTP_USER",
            "SMTP_PASSWORD", "MAIL_FROM");

    /** Must be present, but may be empty: "trust no proxy" is a deliberate choice, not an oversight. */
    static final String TRUSTED_PROXIES = "TRUSTED_PROXIES";

    /**
     * Runs as soon as the settings have been read, before any part of the application is
     * built (BarabarApplication registers it), so the message below is the first and only
     * error. Does nothing outside the production profile.
     */
    public static void check(Environment environment) {
        if (!environment.acceptsProfiles(Profiles.of("prod"))) {
            return;
        }
        List<String> missing = new ArrayList<>();
        for (String name : REQUIRED) {
            String value = environment.getProperty(name);
            if (value == null || value.isBlank()) {
                missing.add(name);
            }
        }
        if (!environment.containsProperty(TRUSTED_PROXIES)) {
            missing.add(TRUSTED_PROXIES);
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "Barabar cannot start in production: these settings are missing: " + String.join(", ", missing)
                            + ". See .env.example.");
        }
        if (!environment.getProperty("APP_ORIGIN", "").startsWith("https://")) {
            throw new IllegalStateException(
                    "Barabar cannot start in production: APP_ORIGIN must be an https:// address, because the"
                            + " session cookie is only ever sent over HTTPS.");
        }
    }

    /** The same check again for any start that did not come through BarabarApplication. */
    @Bean
    static BeanFactoryPostProcessor requiredProductionSettings(Environment environment) {
        return beanFactory -> check(environment);
    }
}
