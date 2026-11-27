package com.barabar.overview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** The overview, the activity timeline and expense search, through the API against MySQL. */
class OverviewActivitySearchTest extends IntegrationTest {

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

    private static String expensesOf(long circle) {
        return "/api/v1/circles/" + circle + "/expenses";
    }

    /** An expense split equally among the people listed. Returns its id. */
    private long spend(Signed who, long circle, String description, long amount, long payer, String category, String date,
            long... among) throws Exception {
        List<String> people = new ArrayList<>();
        for (long id : among) {
            people.add("{'memberId':" + id + "}");
        }
        return idOf(as(who, postJson(expensesOf(circle), json(
                                "{'description':'%s','amountMinor':%d,'paidByMemberId':%d,'category':'%s',"
                                        + "'expenseDate':'%s','splitType':'EQUAL','participants':[%s]}",
                                description, amount, payer, category, date, String.join(",", people)))
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isCreated())
                .andReturn());
    }

    private long settle(Signed who, long circle, long from, long to, long amount) throws Exception {
        return idOf(as(who, postJson("/api/v1/circles/" + circle + "/settlements", json(
                                "{'fromMemberId':%d,'toMemberId':%d,'amountMinor':%d,'settledOn':'2026-11-25'}", from, to, amount))
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isCreated())
                .andReturn());
    }

    /** Three in Goa, two in the flat, across two months and three categories. */
    private void sampleExpenses() throws Exception {
        spend(asha, goa, "Villa booking", 1200000, ashaInGoa, "HOME", "2026-10-28", ashaInGoa, rohitInGoa, meeraInGoa);
        spend(rohit, goa, "Seafood DINNER", 480000, rohitInGoa, "FOOD", "2026-11-20", ashaInGoa, rohitInGoa);
        spend(asha, goa, "Scooter hire 100% fun", 90000, ashaInGoa, "TRAVEL", "2026-11-22", ashaInGoa, rohitInGoa, meeraInGoa);
        spend(rohit, flat, "Dinner at home", 60000, rohitInFlat, "FOOD", "2026-11-21", rohitInFlat, ashaInFlat);
        spend(asha, flat, "Electricity_bill", 300000, ashaInFlat, "HOME", "2026-11-24", rohitInFlat, ashaInFlat);
    }

    @Nested
    class SearchInOneCircle {

        @BeforeEach
        void expenses() throws Exception {
            sampleExpenses();
        }

        @Test
        void findsByTextWhateverTheCase() throws Exception {
            as(asha, get(expensesOf(goa)).param("q", "dinner"))
                    .andExpect(jsonPath("$.items[*].description", contains("Seafood DINNER")))
                    .andExpect(jsonPath("$.totalItems").value(1))
                    .andExpect(jsonPath("$.items[0].circleName").value("Goa 2026"));
            as(asha, get(expensesOf(goa)).param("q", "  VILLA ")).andExpect(jsonPath("$.totalItems").value(1));
            as(asha, get(expensesOf(goa)).param("q", "nothing like this")).andExpect(jsonPath("$.totalItems").value(0));
            // An empty search is no search.
            as(asha, get(expensesOf(goa)).param("q", " ")).andExpect(jsonPath("$.totalItems").value(3));
        }

        @Test
        void treatsPercentAndUnderscoreAsOrdinaryCharacters() throws Exception {
            as(asha, get(expensesOf(goa)).param("q", "100%")).andExpect(jsonPath("$.totalItems").value(1));
            // As a pattern "%" would match everything and "_" any single character.
            as(asha, get(expensesOf(goa)).param("q", "%")).andExpect(jsonPath("$.totalItems").value(1));
            as(asha, get(expensesOf(goa)).param("q", "_")).andExpect(jsonPath("$.totalItems").value(0));
            as(asha, get(expensesOf(flat)).param("q", "y_b")).andExpect(jsonPath("$.totalItems").value(1));
            as(asha, get(expensesOf(flat)).param("q", "!")).andExpect(jsonPath("$.totalItems").value(0));
        }

        @Test
        void filtersByCategoryPayerAndDateRangeAndCombinesThem() throws Exception {
            as(asha, get(expensesOf(goa)).param("category", "FOOD"))
                    .andExpect(jsonPath("$.items[*].description", contains("Seafood DINNER")));
            as(asha, get(expensesOf(goa)).param("paidByMemberId", String.valueOf(ashaInGoa)))
                    .andExpect(jsonPath("$.items[*].description", contains("Scooter hire 100% fun", "Villa booking")));
            // Both ends of the range are included.
            as(asha, get(expensesOf(goa)).param("from", "2026-11-20").param("to", "2026-11-22"))
                    .andExpect(jsonPath("$.items[*].description", contains("Scooter hire 100% fun", "Seafood DINNER")));
            as(asha, get(expensesOf(goa)).param("to", "2026-10-31"))
                    .andExpect(jsonPath("$.items[*].description", contains("Villa booking")));
            as(asha, get(expensesOf(goa)).param("from", "2026-11-01").param("paidByMemberId", String.valueOf(ashaInGoa)))
                    .andExpect(jsonPath("$.items[*].description", contains("Scooter hire 100% fun")));
            as(asha, get(expensesOf(goa)).param("q", "hire").param("category", "FOOD"))
                    .andExpect(jsonPath("$.totalItems").value(0));
        }

        @Test
        void deletedExpensesAreSearchedOnlyWhenAskedFor() throws Exception {
            Long villa = jdbc.queryForObject("SELECT id FROM expenses WHERE description = 'Villa booking'", Long.class);
            as(asha, delete(expensesOf(goa) + "/" + villa)).andExpect(status().isNoContent());

            as(asha, get(expensesOf(goa)).param("q", "villa")).andExpect(jsonPath("$.totalItems").value(0));
            as(asha, get(expensesOf(goa)).param("q", "villa").param("includeDeleted", "true"))
                    .andExpect(jsonPath("$.totalItems").value(1));
        }

        @Test
        void filteredResultsArePagedLikeAnyOtherList() throws Exception {
            as(asha, get(expensesOf(goa)).param("from", "2026-11-01").param("size", "1"))
                    .andExpect(jsonPath("$.items[*].description", contains("Scooter hire 100% fun")))
                    .andExpect(jsonPath("$.totalItems").value(2))
                    .andExpect(jsonPath("$.totalPages").value(2));
            as(asha, get(expensesOf(goa)).param("from", "2026-11-01").param("size", "1").param("page", "1"))
                    .andExpect(jsonPath("$.items[*].description", contains("Seafood DINNER")));
        }

        @Test
        void rejectsFiltersThatMakeNoSense() throws Exception {
            as(asha, get(expensesOf(goa)).param("q", "x".repeat(61)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("q"));
            as(asha, get(expensesOf(goa)).param("from", "2026-11-22").param("to", "2026-11-20"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("to"));
            as(asha, get(expensesOf(goa)).param("category", "PETS"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("category"));
            as(asha, get(expensesOf(goa)).param("from", "yesterday"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("from"));
        }
    }

    @Nested
    class ExpensesAcrossCircles {

        @BeforeEach
        void expenses() throws Exception {
            sampleExpenses();
        }

        @Test
        void listsEveryCircleNewestFirstSayingWhichCircleAndWhatItMeantForTheCaller() throws Exception {
            as(asha, get("/api/v1/expenses"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].description", contains(
                            "Electricity_bill", "Scooter hire 100% fun", "Dinner at home", "Seafood DINNER", "Villa booking")))
                    .andExpect(jsonPath("$.items[*].circleName", contains("Flat 4B", "Goa 2026", "Flat 4B", "Goa 2026", "Goa 2026")))
                    // In the flat she is an ordinary member: she lent half of the bill she paid, and may edit it as its creator.
                    .andExpect(jsonPath("$.items[0].yourNetMinor").value(150000))
                    .andExpect(jsonPath("$.items[0].canEdit").value(true))
                    // Rohit added this one in the flat, where she is not an admin.
                    .andExpect(jsonPath("$.items[2].yourNetMinor").value(-30000))
                    .andExpect(jsonPath("$.items[2].canEdit").value(false))
                    // In Goa she is the admin, so she may edit what Rohit added.
                    .andExpect(jsonPath("$.items[3].canEdit").value(true))
                    .andExpect(jsonPath("$.totalItems").value(5));
        }

        @Test
        void searchesAndFiltersAcrossCircles() throws Exception {
            as(asha, get("/api/v1/expenses").param("q", "dinner"))
                    .andExpect(jsonPath("$.items[*].description", contains("Dinner at home", "Seafood DINNER")));
            as(asha, get("/api/v1/expenses").param("category", "HOME"))
                    .andExpect(jsonPath("$.items[*].description", contains("Electricity_bill", "Villa booking")));
            as(asha, get("/api/v1/expenses").param("category", "HOME").param("from", "2026-11-01"))
                    .andExpect(jsonPath("$.items[*].description", contains("Electricity_bill")));
            as(asha, get("/api/v1/expenses").param("size", "2").param("page", "2"))
                    .andExpect(jsonPath("$.items[*].description", contains("Villa booking")));
            as(asha, get("/api/v1/expenses").param("q", "x".repeat(61))).andExpect(status().isBadRequest());
        }

        @Test
        void showsOnlyCirclesTheCallerIsStillInAndThatStillExist() throws Exception {
            Signed stranger = register("Stranger", "stranger@example.com");
            as(stranger, get("/api/v1/expenses"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(0)))
                    .andExpect(jsonPath("$.totalItems").value(0));
            mvc.perform(get("/api/v1/expenses")).andExpect(status().isUnauthorized());

            // Rohit deletes the flat: its expenses disappear from Asha's list.
            as(rohit, delete("/api/v1/circles/" + flat)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json("{'confirmName':'Flat 4B'}")))
                    .andExpect(status().isNoContent());
            as(asha, get("/api/v1/expenses"))
                    .andExpect(jsonPath("$.totalItems").value(3))
                    .andExpect(jsonPath("$.items[*].circleName", contains("Goa 2026", "Goa 2026", "Goa 2026")));
        }
    }

    @Nested
    class Overview {

        @Test
        void aNewUserSeesZerosAndEmptyLists() throws Exception {
            Signed fresh = register("New Person", "new@example.com");
            as(fresh, get("/api/v1/overview"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.owedToYouMinor").value(0))
                    .andExpect(jsonPath("$.youOweMinor").value(0))
                    .andExpect(jsonPath("$.yourShareThisMonthMinor").value(0))
                    .andExpect(jsonPath("$.month").value("2026-11"))
                    .andExpect(jsonPath("$.circles", hasSize(0)))
                    .andExpect(jsonPath("$.recentExpenses", hasSize(0)));
            mvc.perform(get("/api/v1/overview")).andExpect(status().isUnauthorized());
        }

        @Test
        void theTotalsAreTheSumsOfThePerCircleBalances() throws Exception {
            sampleExpenses();
            // Goa: Asha paid 12,000 + 900 and her shares are 4,000 + 2,400 + 300 = +6,200.
            // Flat: she paid 3,000 and her shares are 300 + 1,500 = +1,200.
            as(asha, get("/api/v1/overview"))
                    .andExpect(jsonPath("$.owedToYouMinor").value(620000 + 120000))
                    .andExpect(jsonPath("$.youOweMinor").value(0))
                    .andExpect(jsonPath("$.circles[*].name", contains("Flat 4B", "Goa 2026")))
                    .andExpect(jsonPath("$.circles[0].yourNetMinor").value(120000))
                    .andExpect(jsonPath("$.circles[1].yourNetMinor").value(620000));
            // Rohit is owed in neither: -1,900 in Goa (paid 4,800; shares 4,000 + 2,400 + 300) and -1,200 in the flat.
            String body = as(rohit, get("/api/v1/overview")).andReturn().getResponse().getContentAsString();
            long owed = ((Number) JsonPath.read(body, "$.owedToYouMinor")).longValue();
            long owe = ((Number) JsonPath.read(body, "$.youOweMinor")).longValue();
            List<Number> nets = JsonPath.read(body, "$.circles[*].yourNetMinor");
            assertThat(owed).isEqualTo(nets.stream().mapToLong(Number::longValue).filter(n -> n > 0).sum());
            assertThat(owe).isEqualTo(-nets.stream().mapToLong(Number::longValue).filter(n -> n < 0).sum());
            assertThat(owe).isEqualTo(190000 + 120000);

            // And each figure matches what the circle's own balances endpoint says.
            as(asha, get("/api/v1/circles/" + goa + "/balances")).andExpect(jsonPath("$.yourNetMinor").value(620000));
            as(asha, get("/api/v1/circles/" + flat + "/balances")).andExpect(jsonPath("$.yourNetMinor").value(120000));
        }

        @Test
        void aCircleWhereYouOweAndOneWhereYouAreOwedAreNotNettedAgainstEachOther() throws Exception {
            spend(asha, goa, "Asha paid", 20000, ashaInGoa, "FOOD", "2026-11-20", ashaInGoa, rohitInGoa);
            spend(rohit, flat, "Rohit paid", 50000, rohitInFlat, "FOOD", "2026-11-20", rohitInFlat, ashaInFlat);

            as(asha, get("/api/v1/overview"))
                    .andExpect(jsonPath("$.owedToYouMinor").value(10000))
                    .andExpect(jsonPath("$.youOweMinor").value(25000));
            // A settlement moves the totals too.
            settle(asha, flat, ashaInFlat, rohitInFlat, 25000);
            as(asha, get("/api/v1/overview"))
                    .andExpect(jsonPath("$.owedToYouMinor").value(10000))
                    .andExpect(jsonPath("$.youOweMinor").value(0));
        }

        @Test
        void yourShareThisMonthCountsOnlyYourOwnSharesOfThisMonthsLiveExpenses() throws Exception {
            sampleExpenses();
            // November, Asha's shares: 2,400 (dinner) + 300 (scooter) + 300 (dinner at home) + 1,500 (electricity).
            // The October villa is left out.
            as(asha, get("/api/v1/overview")).andExpect(jsonPath("$.yourShareThisMonthMinor").value(450000));

            Long scooter = jdbc.queryForObject("SELECT id FROM expenses WHERE description LIKE 'Scooter%'", Long.class);
            as(asha, delete(expensesOf(goa) + "/" + scooter)).andExpect(status().isNoContent());
            as(asha, get("/api/v1/overview")).andExpect(jsonPath("$.yourShareThisMonthMinor").value(420000));
        }

        @Test
        void recentExpensesAreTheFiveNewestAcrossCircles() throws Exception {
            sampleExpenses();
            spend(asha, goa, "Newest of all", 1000, ashaInGoa, "OTHER", "2026-11-25", ashaInGoa, rohitInGoa);

            as(asha, get("/api/v1/overview"))
                    .andExpect(jsonPath("$.recentExpenses", hasSize(5)))
                    .andExpect(jsonPath("$.recentExpenses[*].description", contains(
                            "Newest of all", "Electricity_bill", "Scooter hire 100% fun", "Dinner at home", "Seafood DINNER")))
                    .andExpect(jsonPath("$.recentExpenses[1].circleName").value("Flat 4B"));
        }
    }

    @Nested
    class Activity {

        @Test
        void recordsEveryKindOfEventNewestFirstWithWhoDidIt() throws Exception {
            long expense = spend(asha, goa, "Dinner", 480000, ashaInGoa, "FOOD", "2026-11-20", ashaInGoa, rohitInGoa);
            as(asha, delete(expensesOf(goa) + "/" + expense)).andExpect(status().isNoContent());
            as(asha, post(expensesOf(goa) + "/" + expense + "/restore")).andExpect(status().isOk());
            long payment = settle(rohit, goa, rohitInGoa, ashaInGoa, 240000);
            as(rohit, delete("/api/v1/circles/" + goa + "/settlements/" + payment)).andExpect(status().isNoContent());
            as(asha, patch("/api/v1/circles/" + goa)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json("{'name':'Goa again','version':0}")))
                    .andExpect(status().isOk());

            as(asha, get("/api/v1/circles/" + goa + "/activity"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].type", contains(
                            "CIRCLE_UPDATED", "SETTLEMENT_DELETED", "SETTLEMENT_RECORDED", "EXPENSE_RESTORED",
                            "EXPENSE_DELETED", "EXPENSE_ADDED", "MEMBER_ADDED", "MEMBER_JOINED", "MEMBER_ADDED",
                            "CIRCLE_CREATED")))
                    .andExpect(jsonPath("$.nextBefore").value((Object) null))
                    .andExpect(jsonPath("$.items[0].circleId").value(goa))
                    // The circle's current name, not the name at the time.
                    .andExpect(jsonPath("$.items[9].circleName").value("Goa again"))
                    .andExpect(jsonPath("$.items[0].actor.displayName").value("Asha Rao"))
                    .andExpect(jsonPath("$.items[0].actor.isYou").value(true))
                    .andExpect(jsonPath("$.items[1].actor.displayName").value("Rohit"))
                    .andExpect(jsonPath("$.items[1].actor.isYou").value(false))
                    // The snapshot arrives as a JSON object, not as text.
                    .andExpect(jsonPath("$.items[5].details.description").value("Dinner"))
                    .andExpect(jsonPath("$.items[5].details.amountMinor").value(480000))
                    .andExpect(jsonPath("$.items[5].entityType").value("EXPENSE"))
                    .andExpect(jsonPath("$.items[5].entityId").value(expense))
                    .andExpect(jsonPath("$.items[2].details.from").value("Rohit"))
                    .andExpect(jsonPath("$.items[2].details.to").value("Asha Rao"));
        }

        @Test
        void pagesWithACursorWithoutSkippingOrRepeating() throws Exception {
            for (int i = 1; i <= 7; i++) {
                spend(asha, goa, "Expense " + i, 1000, ashaInGoa, "FOOD", "2026-11-20", ashaInGoa, rohitInGoa);
            }
            // 4 entries from setting the circle up, then 7 expenses.
            List<Integer> seen = new ArrayList<>();
            Long before = null;
            int pages = 0;
            do {
                var request = get("/api/v1/circles/" + goa + "/activity").param("limit", "4");
                String body = as(asha, before == null ? request : request.param("before", String.valueOf(before)))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString();
                List<Integer> ids = JsonPath.read(body, "$.items[*].id");
                seen.addAll(ids);
                Number next = JsonPath.read(body, "$.nextBefore");
                before = next == null ? null : next.longValue();
                pages++;
            } while (before != null);

            assertThat(pages).isEqualTo(3);
            assertThat(seen).hasSize(11).doesNotHaveDuplicates().isSortedAccordingTo((a, b) -> b - a);

            as(asha, get("/api/v1/circles/" + goa + "/activity").param("limit", "100000"))
                    .andExpect(jsonPath("$.items", hasSize(11)));
            as(asha, get("/api/v1/circles/" + goa + "/activity").param("before", "0")).andExpect(status().isBadRequest());
        }

        @Test
        void theCombinedTimelineCoversYourCirclesAndNobodyElses() throws Exception {
            Signed stranger = register("Stranger", "stranger@example.com");
            long elsewhere = createCircle(stranger, "Elsewhere");
            spend(asha, goa, "In Goa", 1000, ashaInGoa, "FOOD", "2026-11-20", ashaInGoa, rohitInGoa);
            spend(rohit, flat, "In the flat", 1000, rohitInFlat, "FOOD", "2026-11-20", rohitInFlat, ashaInFlat);

            as(asha, get("/api/v1/activity"))
                    .andExpect(jsonPath("$.items[0].details.description").value("In the flat"))
                    .andExpect(jsonPath("$.items[0].circleName").value("Flat 4B"))
                    .andExpect(jsonPath("$.items[0].actor.isYou").value(false))
                    .andExpect(jsonPath("$.items[1].details.description").value("In Goa"))
                    .andExpect(jsonPath("$.items[1].actor.isYou").value(true))
                    .andExpect(jsonPath("$.items[*].circleName", containsInAnyOrder(
                            "Flat 4B", "Goa 2026", "Flat 4B", "Flat 4B", "Flat 4B", "Goa 2026", "Goa 2026", "Goa 2026",
                            "Goa 2026")));
            as(stranger, get("/api/v1/activity"))
                    .andExpect(jsonPath("$.items", hasSize(1)))
                    .andExpect(jsonPath("$.items[0].circleName").value("Elsewhere"));
            // Another circle's timeline is not there to be read, and does not admit to existing.
            as(asha, get("/api/v1/circles/" + elsewhere + "/activity")).andExpect(status().isNotFound());
            as(stranger, get("/api/v1/circles/" + goa + "/activity")).andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/activity")).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/v1/circles/" + goa + "/activity")).andExpect(status().isUnauthorized());

            // After Asha leaves the flat (she is settled there apart from this expense, so settle first).
            settle(asha, flat, ashaInFlat, rohitInFlat, 500);
            as(asha, delete("/api/v1/circles/" + flat + "/members/" + ashaInFlat)).andExpect(status().isNoContent());
            as(asha, get("/api/v1/activity")).andExpect(jsonPath("$.items[*].circleName", contains(
                    "Goa 2026", "Goa 2026", "Goa 2026", "Goa 2026", "Goa 2026")));
        }

        @Test
        void aDeletedExpenseCanBeRestoredFromItsEntryByItsCreatorOrAnAdminOnly() throws Exception {
            Signed kabir = register("Kabir Shah", "kabir@example.com");
            join(asha, goa, kabir, "Kabir");
            long expense = spend(rohit, goa, "Dinner", 480000, rohitInGoa, "FOOD", "2026-11-20", ashaInGoa, rohitInGoa);
            as(rohit, delete(expensesOf(goa) + "/" + expense)).andExpect(status().isNoContent());

            String path = "/api/v1/circles/" + goa + "/activity";
            // Rohit created it, Asha is the admin, Kabir is neither.
            as(rohit, get(path))
                    .andExpect(jsonPath("$.items[0].type").value("EXPENSE_DELETED"))
                    .andExpect(jsonPath("$.items[0].canRestore").value(true))
                    .andExpect(jsonPath("$.items[1].canRestore").value(false));
            as(asha, get(path)).andExpect(jsonPath("$.items[0].canRestore").value(true));
            as(kabir, get(path)).andExpect(jsonPath("$.items[0].canRestore").value(false));
            as(asha, get("/api/v1/activity")).andExpect(jsonPath("$.items[0].canRestore").value(true));

            // Restoring it, as the timeline's button does, puts it back into the balances...
            as(asha, get("/api/v1/circles/" + goa + "/balances")).andExpect(jsonPath("$.yourNetMinor").value(0));
            as(asha, post(expensesOf(goa) + "/" + expense + "/restore")).andExpect(status().isOk());
            as(asha, get("/api/v1/circles/" + goa + "/balances")).andExpect(jsonPath("$.yourNetMinor").value(-240000));
            // ...and the old entry no longer offers to.
            as(rohit, get(path))
                    .andExpect(jsonPath("$.items[0].type").value("EXPENSE_RESTORED"))
                    .andExpect(jsonPath("$.items[0].canRestore").value(false))
                    .andExpect(jsonPath("$.items[1].type").value("EXPENSE_DELETED"))
                    .andExpect(jsonPath("$.items[1].canRestore").value(false));

            // Deleted a second time: only the newest deletion entry offers to restore.
            as(rohit, delete(expensesOf(goa) + "/" + expense)).andExpect(status().isNoContent());
            as(rohit, get(path))
                    .andExpect(jsonPath("$.items[0].canRestore").value(true))
                    .andExpect(jsonPath("$.items[2].type").value("EXPENSE_DELETED"))
                    .andExpect(jsonPath("$.items[2].canRestore").value(false));
        }

        @Test
        void aDeletedPaymentCanBeRestoredFromItsEntryToo() throws Exception {
            long payment = settle(rohit, goa, rohitInGoa, ashaInGoa, 5000);
            as(rohit, delete("/api/v1/circles/" + goa + "/settlements/" + payment)).andExpect(status().isNoContent());

            String path = "/api/v1/circles/" + goa + "/activity";
            as(rohit, get(path))
                    .andExpect(jsonPath("$.items[0].type").value("SETTLEMENT_DELETED"))
                    .andExpect(jsonPath("$.items[0].entityId").value(payment))
                    .andExpect(jsonPath("$.items[0].canRestore").value(true));
            as(rohit, post("/api/v1/circles/" + goa + "/settlements/" + payment + "/restore")).andExpect(status().isOk());
            as(rohit, get(path))
                    .andExpect(jsonPath("$.items[0].type").value("SETTLEMENT_RESTORED"))
                    .andExpect(jsonPath("$.items[1].canRestore").value(false));
        }
    }
}
