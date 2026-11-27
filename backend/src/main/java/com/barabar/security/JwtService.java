package com.barabar.security;

import com.barabar.config.AppProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Issues and verifies access tokens: short-lived JWTs signed with HS256.
 * A token carries only the user id, the account's session counter, issue time and expiry.
 */
@Service
public class JwtService {

    private static final int MIN_SECRET_BYTES = 32;
    private static final String EPOCH_CLAIM = "ep";

    /** What a valid token says: whose it is, and the account's session counter when it was issued. */
    public record AccessToken(long userId, int sessionEpoch) {
    }

    private final byte[] secret;
    private final Duration ttl;
    private final Clock clock;

    public JwtService(AppProperties properties, Clock clock) {
        this.secret = properties.auth().jwtSecret().getBytes(StandardCharsets.UTF_8);
        if (secret.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "barabar.auth.jwt-secret (JWT_SECRET) must be at least " + MIN_SECRET_BYTES + " bytes long.");
        }
        this.ttl = properties.auth().accessTokenTtl();
        this.clock = clock;
    }

    public Duration ttl() {
        return ttl;
    }

    public String issue(long userId, int sessionEpoch) {
        Instant now = clock.instant();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(Long.toString(userId))
                .claim(EPOCH_CLAIM, sessionEpoch)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(ttl)))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        try {
            jwt.sign(new MACSigner(secret));
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not sign access token", e);
        }
        return jwt.serialize();
    }

    /**
     * Returns what the token says when it is ours, intact and unexpired; otherwise empty.
     * Never throws: any malformed or forged input is simply "not authenticated". Whether the
     * session counter is still current is the caller's check (JwtAuthFilter).
     */
    public Optional<AccessToken> verify(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            // Pin the algorithm: reject "none" and anything that is not exactly HS256.
            if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm())) {
                return Optional.empty();
            }
            if (!jwt.verify(new MACVerifier(secret))) {
                return Optional.empty();
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Date expiry = claims.getExpirationTime();
            if (expiry == null || !expiry.toInstant().isAfter(clock.instant())) {
                return Optional.empty();
            }
            Integer epoch = claims.getIntegerClaim(EPOCH_CLAIM);
            if (epoch == null) {
                return Optional.empty();
            }
            return Optional.of(new AccessToken(Long.parseLong(claims.getSubject()), epoch));
        } catch (ParseException | JOSEException | NumberFormatException e) {
            return Optional.empty();
        }
    }
}
