package com.barabar.balance;

import com.barabar.balance.Debts.Owed;
import com.barabar.balance.Debts.Payment;
import com.barabar.circle.CircleAccess;
import com.barabar.circle.CircleAccess.Access;
import com.barabar.circle.CircleDtos.MemberBrief;
import com.barabar.common.error.ApiException;
import com.barabar.member.CircleMember;
import com.barabar.member.CircleMemberRepository;
import com.barabar.member.MemberLedger;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A circle's balances: everyone's net position and the payments that would settle it.
 * Nothing here is stored; it is all worked out from the ledger on each request.
 */
@Service
public class BalanceService {

    public enum Mode {
        SIMPLIFIED,
        PAIRWISE
    }

    public record MemberBalance(long memberId, String displayName, long netMinor, boolean active) {
    }

    public record Debt(MemberBrief from, MemberBrief to, long amountMinor, boolean involvesYou) {
    }

    public record BalancesResponse(
            String currency,
            /** The circle's own setting. */
            boolean simplifyDebts,
            /** How {@code debts} was worked out for this response: the setting, unless the request overrode it. */
            Mode mode,
            List<MemberBalance> members,
            List<Debt> debts,
            long yourNetMinor) {
    }

    /**
     * What each person owes each other person directly (docs/ARCHITECTURE.md section 5.5):
     * their shares of expenses the other paid for, less what they have already paid them.
     * A settlement from A to B is counted as B owing A, which takes it off what A owes B.
     */
    private static final String DIRECT_DEBTS = """
            SELECT debtor_id, creditor_id, SUM(amount_minor) AS amount_minor
            FROM (
                SELECT s.member_id AS debtor_id, e.paid_by_member_id AS creditor_id, s.share_minor AS amount_minor
                FROM expense_splits s JOIN expenses e ON e.id = s.expense_id
                WHERE e.circle_id = ? AND e.deleted_at IS NULL AND s.member_id <> e.paid_by_member_id
                UNION ALL
                SELECT to_member_id, from_member_id, amount_minor
                FROM settlements WHERE circle_id = ? AND deleted_at IS NULL
            ) direct
            GROUP BY debtor_id, creditor_id
            """;

    private final CircleAccess access;
    private final CircleMemberRepository members;
    private final MemberLedger ledger;
    private final JdbcTemplate jdbc;

    public BalanceService(CircleAccess access, CircleMemberRepository members, MemberLedger ledger, JdbcTemplate jdbc) {
        this.access = access;
        this.members = members;
        this.ledger = ledger;
        this.jdbc = jdbc;
    }

    /** @param requestedMode "simplified" or "pairwise" to override the circle's setting for this request; null to follow it */
    @Transactional(readOnly = true)
    public BalancesResponse balances(long circleId, long userId, String requestedMode) {
        Access a = access.require(circleId, userId);
        Mode mode = modeFor(requestedMode, a.circle().isSimplifyDebts());

        Map<Long, Long> net = ledger.netBalances(circleId);
        List<Payment> payments = mode == Mode.SIMPLIFIED ? Debts.simplify(net) : Debts.pairwise(directDebts(circleId));

        List<CircleMember> everyone = members.findByCircleIdOrderByIdAsc(circleId);
        Map<Long, String> names =
                everyone.stream().collect(Collectors.toMap(CircleMember::getId, CircleMember::getDisplayName));
        Function<Long, MemberBrief> brief = id -> new MemberBrief(id, names.getOrDefault(id, "Someone"));
        long you = a.member().getId();

        return new BalancesResponse(
                a.circle().getCurrency(),
                a.circle().isSimplifyDebts(),
                mode,
                everyone.stream()
                        // Someone who has left is listed only while the ledger still shows a balance for them.
                        .filter(m -> m.isActive() || net.getOrDefault(m.getId(), 0L) != 0)
                        .map(m -> new MemberBalance(
                                m.getId(), m.getDisplayName(), net.getOrDefault(m.getId(), 0L), m.isActive()))
                        .toList(),
                payments.stream()
                        .map(p -> new Debt(
                                brief.apply(p.fromMemberId()), brief.apply(p.toMemberId()), p.amountMinor(),
                                p.fromMemberId() == you || p.toMemberId() == you))
                        .toList(),
                net.getOrDefault(you, 0L));
    }

    private List<Owed> directDebts(long circleId) {
        return jdbc.query(
                DIRECT_DEBTS,
                (row, n) -> new Owed(row.getLong("debtor_id"), row.getLong("creditor_id"), row.getLong("amount_minor")),
                circleId, circleId);
    }

    private static Mode modeFor(String requested, boolean simplifyDebts) {
        if (requested == null || requested.isBlank()) {
            return simplifyDebts ? Mode.SIMPLIFIED : Mode.PAIRWISE;
        }
        return switch (requested.trim().toLowerCase()) {
            case "simplified" -> Mode.SIMPLIFIED;
            case "pairwise" -> Mode.PAIRWISE;
            default -> throw ApiException.invalidField("mode", "Use simplified or pairwise.");
        };
    }
}
