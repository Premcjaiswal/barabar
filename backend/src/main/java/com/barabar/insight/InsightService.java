package com.barabar.insight;

import com.barabar.circle.CircleAccess;
import com.barabar.common.error.ApiException;
import com.barabar.config.ClockConfig;
import com.barabar.expense.Expense.Category;
import java.math.BigInteger;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Where the caller's own share of spending went (docs/API_SPECIFICATION.md section 10).
 * Every figure is a sum of the caller's shares of expenses, by expense date, in circles they
 * are still in. Settlements and deleted expenses do not count: paying someone back is not spending.
 */
@Service
public class InsightService {

    public record CategoryShare(Category category, long shareMinor, int basisPoints) {
    }

    public record MonthShare(String month, long shareMinor) {
    }

    public record CircleShare(long circleId, String circleName, long shareMinor) {
    }

    public record Insights(
            LocalDate from,
            LocalDate to,
            long totalShareMinor,
            /** All six categories, largest first. The basis points add up to 10000 when the total is above zero. */
            List<CategoryShare> byCategory,
            /** Every month in the range, oldest first, including months with nothing. */
            List<MonthShare> byMonth,
            /** Circles with something in the range, largest first. */
            List<CircleShare> byCircle) {
    }

    static final int MAX_RANGE_MONTHS = 24;

    /** The caller's shares, in scope. Each query adds its own grouping after this. */
    private static final String FROM_YOUR_SHARES = " FROM expense_splits s"
            + " JOIN expenses e ON e.id = s.expense_id"
            + " JOIN circle_members m ON m.id = s.member_id"
            + " JOIN circles c ON c.id = e.circle_id"
            + " WHERE m.user_id = ? AND m.status = 'ACTIVE' AND c.deleted_at IS NULL"
            + " AND e.deleted_at IS NULL AND e.expense_date BETWEEN ? AND ?"
            + " AND (? IS NULL OR e.circle_id = ?)";

    private final JdbcTemplate jdbc;
    private final CircleAccess access;
    private final Clock clock;

    public InsightService(JdbcTemplate jdbc, CircleAccess access, Clock clock) {
        this.jdbc = jdbc;
        this.access = access;
        this.clock = clock;
    }

    /**
     * @param from     defaults to the first day of the month five months ago (six months including this one)
     * @param to       defaults to today
     * @param circleId one circle only, or null for all of the caller's circles
     */
    @Transactional(readOnly = true)
    public Insights forUser(long userId, LocalDate from, LocalDate to, Long circleId) {
        LocalDate today = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE));
        LocalDate end = to != null ? to : today;
        LocalDate start = from != null ? from : YearMonth.from(end).minusMonths(5).atDay(1);
        if (end.isBefore(start)) {
            throw ApiException.invalidField("to", "The end date can't be before the start date.");
        }
        if (start.plusMonths(MAX_RANGE_MONTHS).isBefore(end)) {
            throw ApiException.invalidField("to", "Choose a period of 24 months or less.");
        }
        if (circleId != null) {
            // 404 for a circle the caller is not in, the same as for one that does not exist.
            access.require(circleId, userId);
        }
        Object[] scope = {userId, start, end, circleId, circleId};

        Map<Category, Long> perCategory = new EnumMap<>(Category.class);
        for (Category category : Category.values()) {
            perCategory.put(category, 0L);
        }
        jdbc.query(
                "SELECT e.category, SUM(s.share_minor) AS total" + FROM_YOUR_SHARES + " GROUP BY e.category",
                row -> {
                    perCategory.put(Category.valueOf(row.getString("category")), row.getLong("total"));
                },
                scope);

        Map<String, Long> perMonth = new LinkedHashMap<>();
        for (YearMonth month = YearMonth.from(start); !month.isAfter(YearMonth.from(end)); month = month.plusMonths(1)) {
            perMonth.put(month.toString(), 0L);
        }
        jdbc.query(
                "SELECT DATE_FORMAT(e.expense_date, '%Y-%m') AS month, SUM(s.share_minor) AS total" + FROM_YOUR_SHARES
                        + " GROUP BY DATE_FORMAT(e.expense_date, '%Y-%m')",
                row -> {
                    perMonth.put(row.getString("month"), row.getLong("total"));
                },
                scope);

        List<CircleShare> byCircle = jdbc.query(
                "SELECT c.id, c.name, SUM(s.share_minor) AS total" + FROM_YOUR_SHARES
                        + " GROUP BY c.id, c.name HAVING SUM(s.share_minor) > 0 ORDER BY total DESC, c.id",
                (row, n) -> new CircleShare(row.getLong("id"), row.getString("name"), row.getLong("total")),
                scope);

        Category[] categories = Category.values();
        long[] amounts = new long[categories.length];
        for (int i = 0; i < categories.length; i++) {
            amounts[i] = perCategory.get(categories[i]);
        }
        int[] points = basisPoints(amounts);
        List<CategoryShare> byCategory = new ArrayList<>(IntStream.range(0, categories.length)
                .mapToObj(i -> new CategoryShare(categories[i], amounts[i], points[i]))
                .toList());
        // Largest first; equal amounts keep the usual category order.
        byCategory.sort(Comparator.comparingLong(CategoryShare::shareMinor).reversed());

        long total = 0;
        for (long amount : amounts) {
            total += amount;
        }
        return new Insights(
                start, end, total, byCategory,
                perMonth.entrySet().stream().map(e -> new MonthShare(e.getKey(), e.getValue())).toList(),
                byCircle);
    }

    /**
     * Each amount as a share of the whole in basis points (hundredths of a percent), adding up
     * to exactly 10000. Each is rounded down, and the points left over go to the amounts that
     * lost the largest fractions (the earlier one on a tie), the same largest-remainder rule
     * the split engine uses. All zeros when there is nothing to divide.
     */
    static int[] basisPoints(long[] amounts) {
        int[] points = new int[amounts.length];
        BigInteger total = BigInteger.ZERO;
        for (long amount : amounts) {
            total = total.add(BigInteger.valueOf(amount));
        }
        if (total.signum() <= 0) {
            return points;
        }
        BigInteger[] remainders = new BigInteger[amounts.length];
        int given = 0;
        for (int i = 0; i < amounts.length; i++) {
            BigInteger[] divided = BigInteger.valueOf(amounts[i]).multiply(BigInteger.valueOf(10_000)).divideAndRemainder(total);
            points[i] = divided[0].intValueExact();
            remainders[i] = divided[1];
            given += points[i];
        }
        Integer[] order = IntStream.range(0, amounts.length).boxed().toArray(Integer[]::new);
        java.util.Arrays.sort(order, (a, b) -> {
            int byRemainder = remainders[b].compareTo(remainders[a]);
            return byRemainder != 0 ? byRemainder : Integer.compare(a, b);
        });
        for (int i = 0; i < 10_000 - given; i++) {
            points[order[i]]++;
        }
        return points;
    }
}
