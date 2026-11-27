package com.barabar.security;

import com.barabar.common.error.ApiException;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * In-memory request limits for the endpoints that attackers hammer
 * (docs/ARCHITECTURE.md section 6.5). One bucket per rule and key (an IP address or an email).
 * The address always comes from {@link ClientAddress}, never straight from a request header.
 * Limits are per application instance, which is what a single-server deployment needs.
 */
@Component
public class RateLimiter {

    public enum Rule {
        // Per address the allowances are generous, because a whole college network or mobile
        // carrier can share one address. The per-email limit is the one that protects an account.
        LOGIN_PER_IP(30, Duration.ofMinutes(1)),
        LOGIN_PER_EMAIL(5, Duration.ofMinutes(1)),
        REGISTER_PER_IP(20, Duration.ofHours(1)),
        FORGOT_PASSWORD_PER_IP(5, Duration.ofHours(1)),
        RESEND_VERIFICATION_PER_IP(5, Duration.ofHours(1)),
        // Confirming the current password while signed in (changing it, deleting the account):
        // a stolen session must not be a way to guess the password.
        PASSWORD_CHECK_PER_USER(5, Duration.ofMinutes(1)),
        INVITE_ACCEPT_PER_USER(20, Duration.ofHours(1)),
        INVITE_PREVIEW_PER_IP(30, Duration.ofMinutes(1));

        private final int capacity;
        private final Duration period;

        Rule(int capacity, Duration period) {
            this.capacity = capacity;
            this.period = period;
        }
    }

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    /** Counts one attempt. Throws 429 {@code RATE_LIMITED} with a Retry-After once the limit is used up. */
    public void check(Rule rule, String key) {
        Bucket bucket = buckets.computeIfAbsent(rule.name() + '|' + key, k -> newBucket(rule));
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            long seconds = Math.max(1, Duration.ofNanos(probe.getNanosToWaitForRefill()).toSeconds());
            throw ApiException.rateLimited(seconds);
        }
    }

    private static Bucket newBucket(Rule rule) {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(rule.capacity).refillIntervally(rule.capacity, rule.period))
                .build();
    }

    /** Drops buckets that have fully refilled, so the map cannot grow without bound. */
    @Scheduled(fixedDelay = 10, initialDelay = 10, timeUnit = java.util.concurrent.TimeUnit.MINUTES)
    void evictIdle() {
        buckets.entrySet().removeIf(entry -> {
            String ruleName = entry.getKey().substring(0, entry.getKey().indexOf('|'));
            return entry.getValue().getAvailableTokens() >= Rule.valueOf(ruleName).capacity;
        });
    }

    /** Forgets every counter. For tests. */
    public void reset() {
        buckets.clear();
    }
}
