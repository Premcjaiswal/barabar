package com.barabar.security;

import com.barabar.common.error.ApiException;
import com.barabar.common.error.ErrorCode;
import com.barabar.config.AppProperties;
import com.barabar.user.UserRepository;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Default deny. Everything needs a valid access token except the short public list below
 * (docs/API_SPECIFICATION.md marks the same endpoints as public).
 */
@Configuration
public class SecurityConfig {

    /** Endpoints anyone may call. POST only; every other auth path needs a token. */
    private static final String[] PUBLIC_POST = {
        "/api/v1/auth/register",
        "/api/v1/auth/login",
        "/api/v1/auth/google",
        "/api/v1/auth/refresh",
        "/api/v1/auth/logout",
        "/api/v1/auth/verify-email",
        "/api/v1/auth/forgot-password",
        "/api/v1/auth/reset-password",
        "/api/v1/invitations/preview",
    };

    private static final String[] PUBLIC_GET = {"/api/v1/config", "/actuator/health"};

    private static final String[] API_DOCS = {"/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html"};

    static final String API_CONTENT_SECURITY_POLICY =
            "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

    static final String PERMISSIONS_POLICY =
            "accelerometer=(), camera=(), geolocation=(), gyroscope=(), magnetometer=(), microphone=(), payment=(), usb=()";

    private static boolean isApiDocs(String path) {
        return path.startsWith("/swagger-ui") || path.startsWith("/v3/api-docs");
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtService jwtService,
            UserRepository users,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors,
            @Value("${springdoc.api-docs.enabled:false}") boolean apiDocsEnabled)
            throws Exception {
        http
                // Stateless API authenticated by a bearer header, which browsers never attach on
                // their own, so CSRF tokens do not apply. The two cookie-reading endpoints
                // (refresh, logout) are protected separately by OriginGuard and SameSite=Strict.
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.POST, PUBLIC_POST).permitAll();
                    auth.requestMatchers(HttpMethod.GET, PUBLIC_GET).permitAll();
                    if (apiDocsEnabled) {
                        auth.requestMatchers(HttpMethod.GET, API_DOCS).permitAll();
                    }
                    auth.anyRequest().authenticated();
                })
                // Hand security failures to GlobalExceptionHandler so they use the same problem format.
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((request, response, ex) -> errors.resolveException(
                                request, response, null,
                                new ApiException(ErrorCode.UNAUTHENTICATED, "Please sign in to continue.")))
                        .accessDeniedHandler((request, response, ex) ->
                                errors.resolveException(request, response, null, ApiException.forbidden())))
                // On top of Spring Security's defaults (no caching, no MIME sniffing, HSTS on
                // HTTPS requests). In production Nginx sets the same headers on everything it
                // serves, the web app's pages included; these make sure the API is covered even
                // if it is ever reached another way.
                .headers(h -> h
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(f -> f.deny())
                        .referrerPolicy(r -> r.policy(
                                org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter
                                        .ReferrerPolicy.NO_REFERRER))
                        .addHeaderWriter((request, response) -> {
                            response.setHeader("Permissions-Policy", PERMISSIONS_POLICY);
                            response.setHeader("Cross-Origin-Resource-Policy", "same-origin");
                            // The API serves data, never a page, so nothing it returns may load or
                            // run anything. The development-only documentation pages are the one
                            // exception: they are a page.
                            if (!isApiDocs(request.getRequestURI())) {
                                response.setHeader("Content-Security-Policy", API_CONTENT_SECURITY_POLICY);
                            }
                        }))
                .addFilterBefore(new JwtAuthFilter(jwtService, users), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder(AppProperties properties) {
        return new BCryptPasswordEncoder(properties.auth().bcryptStrength());
    }

    /**
     * Only our own web app may call the API from a browser. In production the app and API
     * share an origin, so this simply refuses every other site.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(AppProperties properties) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of(properties.appOrigin()));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Requested-With"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
