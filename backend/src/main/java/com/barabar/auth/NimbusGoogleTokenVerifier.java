package com.barabar.auth;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.net.URI;
import java.net.URL;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Verifies Google ID tokens against Google's published signing keys: RS256 signature,
 * audience equal to our client id, a Google issuer, and expiry. Keys are fetched on first
 * use and cached, so nothing contacts Google at startup.
 */
public class NimbusGoogleTokenVerifier implements GoogleTokenVerifier {

    private static final Logger log = LoggerFactory.getLogger(NimbusGoogleTokenVerifier.class);
    private static final String GOOGLE_KEYS = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Set<String> ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");

    private final DefaultJWTProcessor<SecurityContext> processor;

    public NimbusGoogleTokenVerifier(String clientId) {
        try {
            URL keysUrl = URI.create(GOOGLE_KEYS).toURL();
            JWKSource<SecurityContext> keys = JWKSourceBuilder.create(keysUrl).build();
            processor = new DefaultJWTProcessor<>();
            processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keys));
            processor.setJWTClaimsSetVerifier(
                    new DefaultJWTClaimsVerifier<>(clientId, null, Set.of("sub", "iss", "exp", "email")));
        } catch (java.net.MalformedURLException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public Optional<GoogleProfile> verify(String idToken) {
        try {
            JWTClaimsSet claims = processor.process(idToken, null);
            if (!ISSUERS.contains(claims.getIssuer())) {
                return Optional.empty();
            }
            Boolean emailVerified = claims.getBooleanClaim("email_verified");
            String name = claims.getStringClaim("name");
            return Optional.of(new GoogleProfile(
                    claims.getSubject(),
                    claims.getStringClaim("email"),
                    Boolean.TRUE.equals(emailVerified),
                    name));
        } catch (Exception e) {
            // Forged, expired, wrong audience, or Google's keys could not be fetched.
            log.info("Google ID token rejected: {}", e.getMessage());
            return Optional.empty();
        }
    }
}
