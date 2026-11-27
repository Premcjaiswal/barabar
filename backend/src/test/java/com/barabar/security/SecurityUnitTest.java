package com.barabar.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.barabar.auth.PasswordPolicy;
import com.barabar.common.error.ApiException;
import com.barabar.common.error.ErrorCode;
import com.barabar.config.AppProperties;
import com.barabar.security.RateLimiter.Rule;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Pure unit tests for the security building blocks. No Spring context and no database. */
class SecurityUnitTest {

    private static final String SECRET = "unit-test-secret-unit-test-secret-0123456789";
    private static final Instant NOW = Instant.parse("2026-11-25T10:00:00Z");

    private static JwtService jwt(String secret, Instant at) {
        var auth = new AppProperties.Auth(secret, Duration.ofMinutes(15), Duration.ofDays(30), true, 4, "");
        var props = new AppProperties(
                "http://localhost:5173", auth, new AppProperties.Mail(AppProperties.Mail.Mode.LOG, "x@y.z"), null);
        return new JwtService(props, Clock.fixed(at, ZoneOffset.UTC));
    }

    @Nested
    class Jwt {

        @Test
        void roundTripsTheUserId() {
            JwtService service = jwt(SECRET, NOW);
            assertThat(service.verify(service.issue(42L, 3))).contains(new JwtService.AccessToken(42L, 3));
        }

        @Test
        void rejectsATokenSignedWithAnotherSecret() {
            String foreign = jwt("another-secret-another-secret-another-secret", NOW).issue(42L, 0);
            assertThat(jwt(SECRET, NOW).verify(foreign)).isEmpty();
        }

        @Test
        void rejectsAnExpiredToken() {
            String token = jwt(SECRET, NOW).issue(42L, 0);
            assertThat(jwt(SECRET, NOW.plus(Duration.ofMinutes(15))).verify(token)).isEmpty();
            assertThat(jwt(SECRET, NOW.plus(Duration.ofMinutes(15)).minusSeconds(1)).verify(token)).contains(new JwtService.AccessToken(42L, 0));
        }

        @Test
        void neverThrowsOnGarbage() {
            JwtService service = jwt(SECRET, NOW);
            for (String garbage : new String[] {"", "a", "a.b", "a.b.c", "....", "eyJhbGciOiJub25lIn0.e30."}) {
                assertThat(service.verify(garbage)).isEmpty();
            }
        }

        @Test
        void refusesToStartWithAShortSecret() {
            assertThatThrownBy(() -> jwt("too-short", NOW))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("at least 32 bytes");
        }
    }

    @Nested
    class Tokens {

        @Test
        void areLongUrlSafeAndUnique() {
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < 1000; i++) {
                String token = SecureTokens.generate();
                assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
                assertThat(seen.add(token)).isTrue();
            }
        }

        @Test
        void hashIsStableSha256Hex() {
            assertThat(SecureTokens.hash("abc"))
                    .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        }
    }

    @Nested
    class Passwords {

        @Test
        void acceptsALongPassphrase() {
            assertThatCode(() -> PasswordPolicy.check("correct horse battery", "password")).doesNotThrowAnyException();
            assertThatCode(() -> PasswordPolicy.check("x".repeat(72), "password")).doesNotThrowAnyException();
        }

        @Test
        void rejectsShortCommonAndOverlongPasswords() {
            for (String bad : new String[] {null, "", "123456789", "password123", "QWERTYUIOP", "x".repeat(73),
                // 25 characters but 75 bytes in UTF-8.
                "अ".repeat(25)}) {
                assertThatThrownBy(() -> PasswordPolicy.check(bad, "password"))
                        .isInstanceOfSatisfying(ApiException.class, e -> {
                            assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                            assertThat(e.fieldErrors().get(0).field()).isEqualTo("password");
                        });
            }
        }
    }

    @Nested
    class Limits {

        @Test
        void allowsTheCapacityThenRefusesWithARetryTime() {
            RateLimiter limiter = new RateLimiter();
            for (int i = 0; i < 5; i++) {
                limiter.check(Rule.LOGIN_PER_EMAIL, "asha@example.com");
            }
            assertThatThrownBy(() -> limiter.check(Rule.LOGIN_PER_EMAIL, "asha@example.com"))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.code()).isEqualTo(ErrorCode.RATE_LIMITED);
                        assertThat(e.retryAfterSeconds()).isBetween(1L, 60L);
                    });
        }

        /** The allowances approved after the Phase 6 verification. A change here should be a decision, not an accident. */
        @Test
        void theAllowancesAreTheApprovedOnes() {
            RateLimiter limiter = new RateLimiter();
            for (int i = 0; i < 20; i++) {
                limiter.check(Rule.REGISTER_PER_IP, "1.2.3.4");
            }
            assertThatThrownBy(() -> limiter.check(Rule.REGISTER_PER_IP, "1.2.3.4")).isInstanceOf(ApiException.class);
            for (int i = 0; i < 30; i++) {
                limiter.check(Rule.LOGIN_PER_IP, "1.2.3.4");
            }
            assertThatThrownBy(() -> limiter.check(Rule.LOGIN_PER_IP, "1.2.3.4")).isInstanceOf(ApiException.class);
            for (int i = 0; i < 5; i++) {
                limiter.check(Rule.LOGIN_PER_EMAIL, "asha@example.com");
            }
            assertThatThrownBy(() -> limiter.check(Rule.LOGIN_PER_EMAIL, "asha@example.com")).isInstanceOf(ApiException.class);
            for (int i = 0; i < 5; i++) {
                limiter.check(Rule.FORGOT_PASSWORD_PER_IP, "1.2.3.4");
                limiter.check(Rule.RESEND_VERIFICATION_PER_IP, "1.2.3.4");
            }
            assertThatThrownBy(() -> limiter.check(Rule.FORGOT_PASSWORD_PER_IP, "1.2.3.4")).isInstanceOf(ApiException.class);
            assertThatThrownBy(() -> limiter.check(Rule.RESEND_VERIFICATION_PER_IP, "1.2.3.4")).isInstanceOf(ApiException.class);
        }

        @Test
        void countsEachKeyAndEachRuleSeparately() {
            RateLimiter limiter = new RateLimiter();
            for (int i = 0; i < 30; i++) {
                limiter.check(Rule.LOGIN_PER_IP, "1.2.3.4");
            }
            assertThatCode(() -> limiter.check(Rule.LOGIN_PER_IP, "5.6.7.8")).doesNotThrowAnyException();
            assertThatCode(() -> limiter.check(Rule.REGISTER_PER_IP, "1.2.3.4")).doesNotThrowAnyException();
        }

        @Test
        void evictionKeepsBucketsThatAreStillCounting() {
            RateLimiter limiter = new RateLimiter();
            for (int i = 0; i < 30; i++) {
                limiter.check(Rule.LOGIN_PER_IP, "1.2.3.4");
            }
            limiter.evictIdle();
            assertThatThrownBy(() -> limiter.check(Rule.LOGIN_PER_IP, "1.2.3.4")).isInstanceOf(ApiException.class);
        }
    }
}
