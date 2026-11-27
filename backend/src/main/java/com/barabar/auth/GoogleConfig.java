package com.barabar.auth;

import com.barabar.config.AppProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Google sign-in is optional. The verifier bean exists only when a client id is configured;
 * without one the application runs normally and {@code /auth/google} answers 404.
 */
@Configuration
public class GoogleConfig {

    @Bean
    @ConditionalOnExpression("'${barabar.auth.google-client-id:}'.trim().length() > 0")
    public GoogleTokenVerifier googleTokenVerifier(AppProperties properties) {
        return new NimbusGoogleTokenVerifier(properties.auth().googleClientId().trim());
    }
}
