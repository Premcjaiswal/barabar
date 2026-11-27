package com.barabar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.barabar.support.IntegrationTest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * The size the plan promises to stay fast at: one circle with 50 members, 5,000 expenses
 * (about 40,000 shares), 500 settlements and 5,000 timeline entries. Every page of that
 * circle must answer within 500 ms, measured against a real MySQL.
 *
 * The timings are written to target/performance.txt.
 */
class PerformanceTest extends IntegrationTest {

    private static final int MEMBERS = 50;
    private static final int EXPENSES = 5_000;
    private static final int SETTLEMENTS = 500;
    private static final long LIMIT_MS = 500;
    private static final int RUNS = 9;

    @Test
    void everyPageOfALargeCircleAnswersWithinHalfASecond() throws Exception {
        Signed asha = register("Asha Rao", "asha@example.com");
        long circle = createCircle(asha, "Large circle");
        long ashaM = jdbc.queryForObject("SELECT id FROM circle_members WHERE circle_id = ?", Long.class, circle);
        long[] members = seed(circle, ashaM);

        String base = "/api/v1/circles/" + circle;
        Map<String, String> pages = new LinkedHashMap<>();
        pages.put("Circle", base);
        pages.put("Members", base + "/members");
        pages.put("Balances and who pays whom", base + "/balances");
        pages.put("Expenses, first page", base + "/expenses");
        pages.put("Expenses, page 40", base + "/expenses?page=40");
        pages.put("Expenses, search", base + "/expenses?q=dinner");
        pages.put("One expense", base + "/expenses/" + jdbc.queryForObject(
                "SELECT MAX(id) FROM expenses WHERE circle_id = ?", Long.class, circle));
        pages.put("Settlements", base + "/settlements");
        pages.put("Circle timeline", base + "/activity");
        pages.put("Repeating expenses", base + "/recurring");
        pages.put("Overview", "/api/v1/overview");
        pages.put("All expenses", "/api/v1/expenses");
        pages.put("All activity", "/api/v1/activity");
        pages.put("Insights", "/api/v1/insights");
        pages.put("Export of everything (CSV)", "/api/v1/me/export.csv");

        StringBuilder report = new StringBuilder();
        report.append("Seeded: %d members, %d expenses, %d shares, %d settlements, %d timeline entries%n".formatted(
                members.length,
                count("expenses", circle), count("expense_splits", circle), count("settlements", circle),
                count("activity_logs", circle)));
        report.append("Median of %d requests each, after warming up. Limit: %d ms.%n%n".formatted(RUNS, LIMIT_MS));

        Map<String, Long> slow = new LinkedHashMap<>();
        for (Map.Entry<String, String> page : pages.entrySet()) {
            for (int i = 0; i < 3; i++) {
                fetch(asha, page.getValue());
            }
            long[] times = new long[RUNS];
            int bytes = 0;
            for (int i = 0; i < RUNS; i++) {
                long start = System.nanoTime();
                MockHttpServletResponse response = fetch(asha, page.getValue());
                times[i] = (System.nanoTime() - start) / 1_000_000;
                bytes = response.getContentAsByteArray().length;
            }
            Arrays.sort(times);
            long median = times[RUNS / 2];
            report.append("%-30s %5d ms   (slowest %5d ms, %,9d bytes)%n".formatted(
                    page.getKey(), median, times[RUNS - 1], bytes));
            if (median > LIMIT_MS) {
                slow.put(page.getKey(), median);
            }
        }
        Files.createDirectories(Path.of("target"));
        Files.writeString(Path.of("target", "performance.txt"), report.toString());
        System.out.println(report);

        // The books of the seeded circle must add up, or the timings measured the wrong thing.
        assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM expenses e WHERE e.circle_id = ? AND e.amount_minor <>"
                                + " (SELECT SUM(s.share_minor) FROM expense_splits s WHERE s.expense_id = e.id)",
                        Integer.class, circle))
                .isZero();
        assertThat(slow).as("pages slower than %d ms", LIMIT_MS).isEmpty();
    }

    private int count(String table, long circle) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE circle_id = ?", Integer.class, circle);
    }

    private MockHttpServletResponse fetch(Signed who, String path) throws Exception {
        MockHttpServletResponse response = as(who, get(path)).andReturn().getResponse();
        assertThat(response.getStatus()).as(path).isEqualTo(200);
        return response;
    }

    /** Fills the circle directly in the database: going through the API 5,000 times would only test patience. */
    private long[] seed(long circle, long firstMember) {
        Random random = new Random(20261127);
        String[] words = {"Dinner", "Groceries", "Taxi", "Rent", "Tickets", "Coffee", "Fuel", "Snacks", "Hotel", "Gift"};
        String[] categories = {"FOOD", "TRAVEL", "HOME", "SHOPPING", "ENTERTAINMENT", "OTHER"};

        List<Object[]> people = new ArrayList<>();
        for (int i = 2; i <= MEMBERS; i++) {
            people.add(new Object[] {circle, "Member " + i});
        }
        jdbc.batchUpdate(
                "INSERT INTO circle_members (circle_id, user_id, display_name, role, status, joined_at)"
                        + " VALUES (?, NULL, ?, 'MEMBER', 'ACTIVE', '2026-01-01 00:00:00')",
                people);
        long[] members = jdbc.queryForList("SELECT id FROM circle_members WHERE circle_id = ? ORDER BY id", Long.class, circle)
                .stream().mapToLong(Long::longValue).toArray();
        assertThat(members).hasSize(MEMBERS);

        List<Object[]> expenses = new ArrayList<>();
        for (int i = 0; i < EXPENSES; i++) {
            long amount = 10_000 + random.nextInt(900_000);
            long payer = members[random.nextInt(members.length)];
            String date = "2026-%02d-%02d".formatted(1 + i % 11, 1 + i % 25);
            expenses.add(new Object[] {
                circle, words[i % words.length] + " " + i, amount, payer, categories[i % categories.length], date, firstMember,
            });
        }
        jdbc.batchUpdate(
                "INSERT INTO expenses (circle_id, description, amount_minor, paid_by_member_id, category, expense_date,"
                        + " split_type, created_by_member_id, version, created_at, updated_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?, 'EQUAL', ?, 0, '2026-11-01 00:00:00', '2026-11-01 00:00:00')",
                expenses);

        List<Object[]> splits = new ArrayList<>();
        List<Object[]> activity = new ArrayList<>();
        jdbc.query("SELECT id, amount_minor, description FROM expenses WHERE circle_id = ? ORDER BY id", row -> {
            long id = row.getLong(1);
            long amount = row.getLong(2);
            int people2 = 6 + random.nextInt(5);
            int from = random.nextInt(members.length);
            long each = amount / people2;
            long extra = amount - each * people2;
            for (int k = 0; k < people2; k++) {
                splits.add(new Object[] {id, circle, members[(from + k) % members.length], each + (k < extra ? 1 : 0)});
            }
            activity.add(new Object[] {
                circle, firstMember, id,
                "{\"description\":\"" + row.getString(3) + "\",\"amountMinor\":" + amount + "}",
            });
        }, circle);
        jdbc.batchUpdate(
                "INSERT INTO expense_splits (expense_id, circle_id, member_id, share_minor) VALUES (?, ?, ?, ?)", splits);
        jdbc.batchUpdate(
                "INSERT INTO activity_logs (circle_id, actor_member_id, type, entity_type, entity_id, details, created_at)"
                        + " VALUES (?, ?, 'EXPENSE_ADDED', 'EXPENSE', ?, ?, '2026-11-01 00:00:00')",
                activity);

        List<Object[]> settlements = new ArrayList<>();
        for (int i = 0; i < SETTLEMENTS; i++) {
            int from = random.nextInt(members.length);
            int to = (from + 1 + random.nextInt(members.length - 1)) % members.length;
            settlements.add(new Object[] {circle, members[from], members[to], 1_000 + random.nextInt(50_000), firstMember});
        }
        jdbc.batchUpdate(
                "INSERT INTO settlements (circle_id, from_member_id, to_member_id, amount_minor, settled_on,"
                        + " created_by_member_id, created_at) VALUES (?, ?, ?, ?, '2026-11-20', ?, '2026-11-20 00:00:00')",
                settlements);
        return members;
    }
}
