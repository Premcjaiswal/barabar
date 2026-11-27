package com.barabar.member;

import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * What the money tables say about a circle's members. Membership rules depend on two
 * questions: is this member settled, and does anything in the ledger refer to them.
 *
 * Balances are computed from the ledger every time and never stored, so they cannot drift
 * out of step with it (docs/ARCHITECTURE.md section 5.4). The one formula for a net balance
 * lives in {@link #netBalances(long)}; everything else that needs a balance asks here.
 *
 * This uses SQL directly, rather than the expense and settlement repositories, so the
 * member package does not depend on packages that depend on it.
 */
@Component
public class MemberLedger {

    /**
     * Every line of the ledger as a change to one member's balance:
     * paying for an expense raises it, a share of an expense lowers it,
     * paying a settlement raises it and receiving one lowers it. Deleted rows do not count.
     */
    private static final String NET_BALANCES = """
            SELECT member_id, SUM(delta) AS net_minor
            FROM (
                SELECT paid_by_member_id AS member_id, amount_minor AS delta
                FROM expenses WHERE circle_id = ? AND deleted_at IS NULL
                UNION ALL
                SELECT s.member_id, -s.share_minor
                FROM expense_splits s JOIN expenses e ON e.id = s.expense_id
                WHERE e.circle_id = ? AND e.deleted_at IS NULL
                UNION ALL
                SELECT from_member_id, amount_minor
                FROM settlements WHERE circle_id = ? AND deleted_at IS NULL
                UNION ALL
                SELECT to_member_id, -amount_minor
                FROM settlements WHERE circle_id = ? AND deleted_at IS NULL
            ) ledger
            GROUP BY member_id
            """;

    private final JdbcTemplate jdbc;

    public MemberLedger(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Net balance in paise of every member the ledger mentions. Positive means the circle
     * owes them; negative means they owe. A member who is not in the map is at zero.
     * The values always add up to zero.
     */
    public Map<Long, Long> netBalances(long circleId) {
        Map<Long, Long> net = new HashMap<>();
        jdbc.query(
                NET_BALANCES,
                row -> {
                    net.put(row.getLong("member_id"), row.getLong("net_minor"));
                },
                circleId, circleId, circleId, circleId);
        return net;
    }

    /** One member's net balance in paise. */
    public long netBalanceMinor(CircleMember member) {
        return netBalances(member.getCircleId()).getOrDefault(member.getId(), 0L);
    }

    /**
     * True when any expense, share, settlement or repeating expense mentions this member, deleted ones included:
     * a deleted entry can be restored, so the people in it must not disappear.
     */
    public boolean isReferenced(CircleMember member) {
        Long id = member.getId();
        Integer count = jdbc.queryForObject(
                "SELECT (SELECT COUNT(*) FROM expenses WHERE paid_by_member_id = ? OR created_by_member_id = ?)"
                        + " + (SELECT COUNT(*) FROM expense_splits WHERE member_id = ?)"
                        + " + (SELECT COUNT(*) FROM settlements"
                        + "    WHERE from_member_id = ? OR to_member_id = ? OR created_by_member_id = ?)"
                        + " + (SELECT COUNT(*) FROM recurring_expenses WHERE paid_by_member_id = ? OR created_by_member_id = ?)"
                        + " + (SELECT COUNT(*) FROM recurring_expense_splits WHERE member_id = ?)",
                Integer.class, id, id, id, id, id, id, id, id, id);
        return count != null && count > 0;
    }

    /**
     * Pauses every active repeating expense that this member pays for or shares in, and flags
     * it as needing attention: once they have left, it can no longer produce a valid expense,
     * and choosing a new split is a decision for a person. Returns how many were paused.
     */
    public int pauseRecurringFor(CircleMember member) {
        Long id = member.getId();
        return jdbc.update(
                "UPDATE recurring_expenses SET status = 'PAUSED', needs_attention = TRUE, version = version + 1,"
                        + " updated_at = UTC_TIMESTAMP(6)"
                        + " WHERE circle_id = ? AND status = 'ACTIVE' AND (paid_by_member_id = ?"
                        + " OR id IN (SELECT recurring_id FROM (SELECT recurring_id FROM recurring_expense_splits"
                        + " WHERE member_id = ?) AS theirs))",
                member.getCircleId(), id, id);
    }
}
