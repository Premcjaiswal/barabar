package com.barabar.maintenance;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Erases for good what the application no longer needs (docs/DATABASE_SCHEMA.md section 4):
 * circles deleted more than 30 days ago, and sign-in tokens, emailed links and invitations
 * that expired more than 30 days ago.
 *
 * The Privacy page promises the first of these to users, so the 30 days here and the wording
 * there must stay in step.
 */
@Service
public class PurgeService {

    /** How long a deleted circle, or an expired token or invitation, is kept before it is erased. */
    public static final Duration RETENTION = Duration.ofDays(30);

    /**
     * A deleted circle's rows, children before parents. Member references from the money
     * tables are ON DELETE RESTRICT on purpose, so the order is spelled out here instead of
     * being left to cascades.
     */
    private static final List<String> CIRCLE_TABLES = List.of(
            "activity_logs",
            "invitations",
            "recurring_expense_splits",
            "expense_splits",
            "expenses",
            "recurring_expenses",
            "settlements",
            "circle_members");

    public record TokenCounts(int refreshTokens, int authTokens, int invitations) {

        public int total() {
            return refreshTokens + authTokens + invitations;
        }
    }

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public PurgeService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * The database keeps every timestamp in UTC. A LocalDateTime is sent exactly as it is,
     * so the comparison does not depend on the time zone the server happens to run in.
     */
    private LocalDateTime cutoff() {
        return LocalDateTime.ofInstant(clock.instant().minus(RETENTION), ZoneOffset.UTC);
    }

    /** Ids of the circles that were deleted long enough ago to be erased. */
    public List<Long> circlesDue() {
        return jdbc.queryForList(
                "SELECT id FROM circles WHERE deleted_at IS NOT NULL AND deleted_at < ? ORDER BY id",
                Long.class, cutoff());
    }

    /**
     * Erases one deleted circle and everything in it, in one transaction. Returns false,
     * touching nothing, when the circle is not (or no longer) due.
     */
    @Transactional
    public boolean purgeCircle(long circleId) {
        // The lock comes first, and the condition is checked again under it.
        List<Long> locked = jdbc.queryForList(
                "SELECT id FROM circles WHERE id = ? AND deleted_at IS NOT NULL AND deleted_at < ? FOR UPDATE",
                Long.class, circleId, cutoff());
        if (locked.isEmpty()) {
            return false;
        }
        for (String table : CIRCLE_TABLES) {
            jdbc.update("DELETE FROM " + table + " WHERE circle_id = ?", circleId);
        }
        jdbc.update("DELETE FROM circles WHERE id = ?", circleId);
        return true;
    }

    /** Erases refresh tokens, emailed links and invitations that expired more than 30 days ago. */
    @Transactional
    public TokenCounts purgeExpiredTokens() {
        LocalDateTime cutoff = cutoff();
        return new TokenCounts(
                jdbc.update("DELETE FROM refresh_tokens WHERE expires_at < ?", cutoff),
                jdbc.update("DELETE FROM auth_tokens WHERE expires_at < ?", cutoff),
                jdbc.update("DELETE FROM invitations WHERE expires_at < ?", cutoff));
    }
}
