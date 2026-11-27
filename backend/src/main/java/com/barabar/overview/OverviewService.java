package com.barabar.overview;

import com.barabar.circle.CircleDtos.CircleSummary;
import com.barabar.circle.CircleService;
import com.barabar.config.ClockConfig;
import com.barabar.expense.ExpenseDtos.ExpenseResponse;
import com.barabar.expense.ExpenseService;
import com.barabar.expense.ExpenseService.ExpenseFilter;
import java.time.Clock;
import java.time.YearMonth;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The signed-in user's home screen in one response (docs/API_SPECIFICATION.md section 10).
 * It adds nothing of its own to the arithmetic: the totals are sums of the same per-circle
 * balances the circle pages show.
 */
@Service
public class OverviewService {

    public record Overview(
            long owedToYouMinor,
            long youOweMinor,
            long yourShareThisMonthMinor,
            /** The month the share is for, as YYYY-MM, in Indian time. */
            String month,
            List<CircleSummary> circles,
            List<ExpenseResponse> recentExpenses) {
    }

    private static final int RECENT_EXPENSES = 5;

    private final CircleService circles;
    private final ExpenseService expenses;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public OverviewService(CircleService circles, ExpenseService expenses, JdbcTemplate jdbc, Clock clock) {
        this.circles = circles;
        this.expenses = expenses;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Overview forUser(long userId) {
        List<CircleSummary> mine = circles.listFor(userId);
        long owedToYou = mine.stream().mapToLong(CircleSummary::yourNetMinor).filter(net -> net > 0).sum();
        long youOwe = -mine.stream().mapToLong(CircleSummary::yourNetMinor).filter(net -> net < 0).sum();

        YearMonth month = YearMonth.now(clock.withZone(ClockConfig.BUSINESS_ZONE));
        // The caller's own shares of this month's expenses, in circles they are still in.
        Long share = jdbc.queryForObject(
                "SELECT COALESCE(SUM(s.share_minor), 0)"
                        + " FROM expense_splits s"
                        + " JOIN expenses e ON e.id = s.expense_id"
                        + " JOIN circle_members m ON m.id = s.member_id"
                        + " JOIN circles c ON c.id = e.circle_id"
                        + " WHERE m.user_id = ? AND m.status = 'ACTIVE' AND c.deleted_at IS NULL"
                        + " AND e.deleted_at IS NULL AND e.expense_date BETWEEN ? AND ?",
                Long.class, userId, month.atDay(1), month.atEndOfMonth());

        return new Overview(
                owedToYou,
                youOwe,
                share == null ? 0 : share,
                month.toString(),
                mine,
                expenses.listAcrossCircles(userId, 0, RECENT_EXPENSES, ExpenseFilter.none(false)).items());
    }
}
