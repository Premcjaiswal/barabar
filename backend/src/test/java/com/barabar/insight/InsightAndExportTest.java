package com.barabar.insight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

/** Insights and the CSV export, through the API against MySQL. The test clock is on 25 Nov 2026. */
class InsightAndExportTest extends IntegrationTest {

    private Signed asha;
    private Signed rohit;
    /** Asha is the admin; Rohit has joined; Meera is a placeholder. */
    private long goa;
    private long ashaInGoa;
    private long rohitInGoa;
    private long meeraInGoa;
    /** Rohit is the admin; Asha has joined. */
    private long flat;
    private long rohitInFlat;
    private long ashaInFlat;

    @BeforeEach
    void setUp() throws Exception {
        asha = register("Asha Rao", "asha@example.com");
        rohit = register("Rohit Verma", "rohit@example.com");
        goa = createCircle(asha, "Goa 2026");
        ashaInGoa = jdbc.queryForObject("SELECT id FROM circle_members WHERE circle_id = ?", Long.class, goa);
        rohitInGoa = join(asha, goa, rohit, "Rohit");
        meeraInGoa = addPerson(asha, goa, "Meera");
        flat = createCircle(rohit, "Flat 4B");
        rohitInFlat = jdbc.queryForObject("SELECT id FROM circle_members WHERE circle_id = ?", Long.class, flat);
        ashaInFlat = join(rohit, flat, asha, "Asha");
    }

    private long spend(Signed who, long circle, String description, long amount, long payer, String category, String date,
            long... among) throws Exception {
        List<String> people = new ArrayList<>();
        for (long id : among) {
            people.add("{\"memberId\":" + id + "}");
        }
        String body = "{\"description\":" + quoted(description) + ",\"amountMinor\":" + amount + ",\"paidByMemberId\":" + payer
                + ",\"category\":\"" + category + "\",\"expenseDate\":\"" + date + "\",\"splitType\":\"EQUAL\",\"participants\":["
                + String.join(",", people) + "]}";
        return idOf(as(who, postJson("/api/v1/circles/" + circle + "/expenses", body)
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isCreated())
                .andReturn());
    }

    /** A JSON string literal, so descriptions may contain quotes and apostrophes. */
    private static String quoted(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private void settle(Signed who, long circle, long from, long to, long amount, String note) throws Exception {
        as(who, postJson("/api/v1/circles/" + circle + "/settlements",
                        "{\"fromMemberId\":" + from + ",\"toMemberId\":" + to + ",\"amountMinor\":" + amount
                                + ",\"settledOn\":\"2026-11-25\",\"note\":" + (note == null ? "null" : quoted(note)) + "}")
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isCreated());
    }

    /**
     * Asha's shares: Aug travel 4,000.00 (Goa); Oct home 1,500.00 (flat); Nov food 2,400.00 (Goa),
     * Nov food 300.00 (flat), Nov travel 300.01 (Goa, her share of 900.02 among three).
     */
    private void sampleExpenses() throws Exception {
        spend(asha, goa, "Flights", 1200000, ashaInGoa, "TRAVEL", "2026-08-10", ashaInGoa, rohitInGoa, meeraInGoa);
        spend(asha, flat, "Electricity", 300000, ashaInFlat, "HOME", "2026-10-28", rohitInFlat, ashaInFlat);
        spend(rohit, goa, "Dinner", 480000, rohitInGoa, "FOOD", "2026-11-20", ashaInGoa, rohitInGoa);
        spend(rohit, flat, "Groceries", 60000, rohitInFlat, "FOOD", "2026-11-21", rohitInFlat, ashaInFlat);
        spend(asha, goa, "Scooter", 90002, ashaInGoa, "TRAVEL", "2026-11-22", ashaInGoa, rohitInGoa, meeraInGoa);
    }

    @Nested
    class Insights {

        @Test
        void byDefaultCoversSixMonthsToTodayAndTotalsTheCallersOwnShares() throws Exception {
            sampleExpenses();
            long expected = 400000 + 150000 + 240000 + 30000 + 30001;

            as(asha, get("/api/v1/insights"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.from").value("2026-06-01"))
                    .andExpect(jsonPath("$.to").value("2026-11-25"))
                    .andExpect(jsonPath("$.totalShareMinor").value(expected))
                    // All six categories, largest first; the three with nothing keep their usual order.
                    .andExpect(jsonPath("$.byCategory[*].category", contains(
                            "TRAVEL", "FOOD", "HOME", "SHOPPING", "ENTERTAINMENT", "OTHER")))
                    .andExpect(jsonPath("$.byCategory[*].shareMinor", contains(430001, 270000, 150000, 0, 0, 0)))
                    // Every month in the range, including the empty ones.
                    .andExpect(jsonPath("$.byMonth[*].month", contains(
                            "2026-06", "2026-07", "2026-08", "2026-09", "2026-10", "2026-11")))
                    .andExpect(jsonPath("$.byMonth[*].shareMinor", contains(0, 0, 400000, 0, 150000, 300001)))
                    .andExpect(jsonPath("$.byCircle[*].circleName", contains("Goa 2026", "Flat 4B")))
                    .andExpect(jsonPath("$.byCircle[*].shareMinor", contains(670001, 180000)));
        }

        @Test
        void everyBreakdownAddsUpToTheTotalAndThePercentagesToExactlyOneHundred() throws Exception {
            sampleExpenses();
            String body = as(asha, get("/api/v1/insights")).andReturn().getResponse().getContentAsString();
            long total = ((Number) JsonPath.read(body, "$.totalShareMinor")).longValue();

            for (String breakdown : List.of("byCategory", "byMonth", "byCircle")) {
                List<Number> parts = JsonPath.read(body, "$." + breakdown + "[*].shareMinor");
                assertThat(parts.stream().mapToLong(Number::longValue).sum()).as(breakdown).isEqualTo(total);
            }
            List<Integer> points = JsonPath.read(body, "$.byCategory[*].basisPoints");
            assertThat(points.stream().mapToInt(Integer::intValue).sum()).isEqualTo(10000);
            // 430001, 270000 and 150000 of 850001.
            assertThat(points).containsExactly(5059, 3176, 1765, 0, 0, 0);

            // The total is exactly what the database says Asha's shares in the range come to.
            Long fromLedger = jdbc.queryForObject(
                    "SELECT SUM(s.share_minor) FROM expense_splits s JOIN expenses e ON e.id = s.expense_id"
                            + " WHERE s.member_id IN (?, ?) AND e.deleted_at IS NULL AND e.expense_date >= '2026-06-01'",
                    Long.class, ashaInGoa, ashaInFlat);
            assertThat(total).isEqualTo(fromLedger);
        }

        @Test
        void aDateRangeAndACircleNarrowIt() throws Exception {
            sampleExpenses();
            as(asha, get("/api/v1/insights").param("from", "2026-11-01").param("to", "2026-11-21"))
                    .andExpect(jsonPath("$.totalShareMinor").value(270000))
                    .andExpect(jsonPath("$.byMonth", hasSize(1)))
                    .andExpect(jsonPath("$.byCategory[0].category").value("FOOD"))
                    .andExpect(jsonPath("$.byCategory[0].basisPoints").value(10000));
            // Both ends of the range are included.
            as(asha, get("/api/v1/insights").param("from", "2026-11-22").param("to", "2026-11-22"))
                    .andExpect(jsonPath("$.totalShareMinor").value(30001));
            as(asha, get("/api/v1/insights").param("circleId", String.valueOf(flat)))
                    .andExpect(jsonPath("$.totalShareMinor").value(180000))
                    .andExpect(jsonPath("$.byCircle", hasSize(1)))
                    .andExpect(jsonPath("$.byCircle[0].circleName").value("Flat 4B"));
            // Only "from" given: runs to today. Only "to" given: six months ending there.
            as(asha, get("/api/v1/insights").param("from", "2026-10-01"))
                    .andExpect(jsonPath("$.to").value("2026-11-25"))
                    .andExpect(jsonPath("$.totalShareMinor").value(450001));
            as(asha, get("/api/v1/insights").param("to", "2026-08-31"))
                    .andExpect(jsonPath("$.from").value("2026-03-01"))
                    .andExpect(jsonPath("$.totalShareMinor").value(400000));
        }

        @Test
        void settlementsDeletedExpensesAndOtherPeoplesSharesDoNotCount() throws Exception {
            sampleExpenses();
            // Rohit sees his own shares, not Asha's.
            as(rohit, get("/api/v1/insights")).andExpect(jsonPath("$.totalShareMinor").value(400000 + 150000 + 240000 + 30000 + 30001));
            // Meera's share of the scooter rounds differently; Rohit's happens to equal Asha's here. Prove the point with a one-sided expense.
            spend(asha, goa, "Only Rohit", 77700, ashaInGoa, "OTHER", "2026-11-23", rohitInGoa);
            as(asha, get("/api/v1/insights")).andExpect(jsonPath("$.totalShareMinor").value(850001));
            as(rohit, get("/api/v1/insights")).andExpect(jsonPath("$.totalShareMinor").value(850001 + 77700));

            // Paying someone back is not spending.
            settle(asha, flat, ashaInFlat, rohitInFlat, 5000, null);
            as(asha, get("/api/v1/insights")).andExpect(jsonPath("$.totalShareMinor").value(850001));

            Long dinner = jdbc.queryForObject("SELECT id FROM expenses WHERE description = 'Dinner'", Long.class);
            as(rohit, delete("/api/v1/circles/" + goa + "/expenses/" + dinner)).andExpect(status().isNoContent());
            as(asha, get("/api/v1/insights")).andExpect(jsonPath("$.totalShareMinor").value(850001 - 240000));
        }

        @Test
        void aCircleYouHaveLeftOrThatWasDeletedDropsOut() throws Exception {
            spend(asha, goa, "In Goa", 20000, ashaInGoa, "FOOD", "2026-11-20", ashaInGoa, rohitInGoa);
            spend(asha, flat, "Asha alone", 5000, ashaInFlat, "FOOD", "2026-11-20", ashaInFlat);
            as(asha, get("/api/v1/insights")).andExpect(jsonPath("$.totalShareMinor").value(15000));

            // She paid for herself only, so she is settled in the flat and can leave it.
            as(asha, delete("/api/v1/circles/" + flat + "/members/" + ashaInFlat)).andExpect(status().isNoContent());
            as(asha, get("/api/v1/insights"))
                    .andExpect(jsonPath("$.totalShareMinor").value(10000))
                    .andExpect(jsonPath("$.byCircle[*].circleName", contains("Goa 2026")));
            as(asha, get("/api/v1/insights").param("circleId", String.valueOf(flat))).andExpect(status().isNotFound());
        }

        @Test
        void withNoSpendingEverythingIsZeroButTheShapeIsTheSame() throws Exception {
            as(asha, get("/api/v1/insights"))
                    .andExpect(jsonPath("$.totalShareMinor").value(0))
                    .andExpect(jsonPath("$.byCategory", hasSize(6)))
                    .andExpect(jsonPath("$.byCategory[*].basisPoints", contains(0, 0, 0, 0, 0, 0)))
                    .andExpect(jsonPath("$.byMonth", hasSize(6)))
                    .andExpect(jsonPath("$.byCircle", hasSize(0)));
        }

        @Test
        void rejectsRangesThatMakeNoSenseAndCirclesThatAreNotYours() throws Exception {
            as(asha, get("/api/v1/insights").param("from", "2026-11-22").param("to", "2026-11-20"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("to"));
            // Exactly 24 months is allowed; a day more is not.
            as(asha, get("/api/v1/insights").param("from", "2024-11-25").param("to", "2026-11-25"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.byMonth", hasSize(25)));
            as(asha, get("/api/v1/insights").param("from", "2024-11-24").param("to", "2026-11-25"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("to"));
            as(asha, get("/api/v1/insights").param("from", "last week")).andExpect(status().isBadRequest());

            Signed stranger = register("Stranger", "stranger@example.com");
            long elsewhere = createCircle(stranger, "Elsewhere");
            as(asha, get("/api/v1/insights").param("circleId", String.valueOf(elsewhere))).andExpect(status().isNotFound());
            as(asha, get("/api/v1/insights").param("circleId", "999999")).andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/insights")).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    class Export {

        private String[] exportLines(Signed who) throws Exception {
            MockHttpServletResponse response = as(who, get("/api/v1/me/export.csv"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse();
            String text = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
            assertThat(text).startsWith("﻿");
            assertThat(text).endsWith("\r\n");
            return text.substring(1).split("\r\n");
        }

        @Test
        void isADownloadableUtf8FileThatNothingShouldCache() throws Exception {
            MockHttpServletResponse response = as(asha, get("/api/v1/me/export.csv")).andReturn().getResponse();

            assertThat(response.getContentType()).isEqualToIgnoringCase("text/csv; charset=UTF-8");
            assertThat(response.getHeader("Content-Disposition"))
                    .isEqualTo("attachment; filename=\"barabar-export-2026-11-25.csv\"");
            assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
            // The first three bytes are the UTF-8 byte-order mark, which Excel needs.
            byte[] bytes = response.getContentAsByteArray();
            assertThat(new byte[] {bytes[0], bytes[1], bytes[2]})
                    .containsExactly((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
            assertThat(exportLines(asha)).containsExactly(
                    "type,circle,date,description,category,paid_by,amount_minor,member,share_minor,split_type,note,recorded_at");
        }

        @Test
        void hasOneRowForEachShareOfEachExpenseAndOneForEachSettlement() throws Exception {
            spend(asha, goa, "Dinner", 100000, ashaInGoa, "FOOD", "2026-11-20", ashaInGoa, rohitInGoa, meeraInGoa);
            settle(rohit, goa, rohitInGoa, ashaInGoa, 33333, "UPI");

            String[] lines = exportLines(asha);
            assertThat(lines).hasSize(5);
            assertThat(lines[1]).startsWith("EXPENSE,Goa 2026,2026-11-20,Dinner,FOOD,Asha Rao,100000,Asha Rao,33334,EQUAL,,2026-11-25T10:00:00Z");
            assertThat(lines[2]).startsWith("EXPENSE,Goa 2026,2026-11-20,Dinner,FOOD,Asha Rao,100000,Rohit,33333,EQUAL,,");
            assertThat(lines[3]).startsWith("EXPENSE,Goa 2026,2026-11-20,Dinner,FOOD,Asha Rao,100000,Meera,33333,EQUAL,,");
            // For a settlement: paid_by is the payer, member the receiver, and the share is the whole amount.
            assertThat(lines[4]).isEqualTo("SETTLEMENT,Goa 2026,2026-11-25,,,Rohit,33333,Asha Rao,33333,,UPI,2026-11-25T10:00:00Z");
            // Rohit is in the same circle, so he gets the same rows.
            assertThat(exportLines(rohit)).containsExactly(lines);
        }

        @Test
        void keepsRupeeSignsAndNonLatinNamesAndQuotesWhatNeedsQuoting() throws Exception {
            long aasha = addPerson(asha, goa, "आशा");
            spend(asha, goa, "चाय, samosa & \"extra\" ₹", 5000, ashaInGoa, "FOOD", "2026-11-20", ashaInGoa, aasha);

            String[] lines = exportLines(asha);
            assertThat(lines[1]).startsWith("EXPENSE,Goa 2026,2026-11-20,\"चाय, samosa & \"\"extra\"\" ₹\",FOOD,Asha Rao,5000,Asha Rao,2500,");
            assertThat(lines[2]).contains(",5000,आशा,2500,");
        }

        @Test
        void defusesCellsThatASpreadsheetWouldRunAsFormulas() throws Exception {
            long evil = addPerson(asha, goa, "=cmd|x");
            spend(asha, goa, "=HYPERLINK(\"http://evil.example\")", 5000, ashaInGoa, "FOOD", "2026-11-20", ashaInGoa, evil);
            spend(asha, goa, "+91 call", 5000, ashaInGoa, "FOOD", "2026-11-21", ashaInGoa);
            spend(asha, goa, "@home", 5000, ashaInGoa, "FOOD", "2026-11-22", ashaInGoa);
            settle(asha, goa, ashaInGoa, rohitInGoa, 100, "-10 discount");

            String[] lines = exportLines(asha);
            assertThat(lines[1]).contains(",\"'=HYPERLINK(\"\"http://evil.example\"\")\",");
            assertThat(lines[2]).contains(",'=cmd|x,");
            assertThat(lines[3]).contains(",'+91 call,");
            assertThat(lines[4]).contains(",'@home,");
            assertThat(lines[5]).contains(",'-10 discount,");
            // No cell anywhere begins with a formula character.
            for (String line : lines) {
                for (String cell : line.split(",")) {
                    assertThat(cell).doesNotStartWith("=").doesNotStartWith("+").doesNotStartWith("@");
                    assertThat(cell.startsWith("-")).isFalse();
                }
            }
        }

        @Test
        void leavesOutDeletedThingsAndCirclesThatAreNotYours() throws Exception {
            long gone = spend(asha, goa, "Deleted one", 5000, ashaInGoa, "FOOD", "2026-11-20", ashaInGoa, rohitInGoa);
            as(asha, delete("/api/v1/circles/" + goa + "/expenses/" + gone)).andExpect(status().isNoContent());
            spend(asha, goa, "Kept", 5000, ashaInGoa, "FOOD", "2026-11-20", ashaInGoa);
            spend(rohit, flat, "In the flat", 5000, rohitInFlat, "HOME", "2026-11-20", rohitInFlat);

            Signed stranger = register("Stranger", "stranger@example.com");
            long elsewhere = createCircle(stranger, "Elsewhere");
            Long strangerM = jdbc.queryForObject("SELECT id FROM circle_members WHERE circle_id = ?", Long.class, elsewhere);
            spend(stranger, elsewhere, "Not yours", 5000, strangerM, "FOOD", "2026-11-20", strangerM);

            String all = String.join("\n", exportLines(asha));
            assertThat(all).contains("Kept").contains("In the flat").doesNotContain("Deleted one").doesNotContain("Not yours");
            assertThat(String.join("\n", exportLines(stranger))).contains("Not yours").doesNotContain("Kept");
            mvc.perform(get("/api/v1/me/export.csv")).andExpect(status().isUnauthorized());
        }
    }
}
