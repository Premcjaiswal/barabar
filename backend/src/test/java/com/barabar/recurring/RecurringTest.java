package com.barabar.recurring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.support.IntegrationTest;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;

/** Repeating expenses through the API, and the daily job, against MySQL. The test clock starts on 25 Nov 2026. */
class RecurringTest extends IntegrationTest {

    @Autowired
    private RecurringJob job;

    private Signed asha;
    private Signed rohit;
    private long circle;
    private long ashaM;
    private long rohitM;
    /** A placeholder: in the circle by name, with no account. */
    private long meeraM;
    private String base;

    @BeforeEach
    void setUp() throws Exception {
        asha = register("Asha Rao", "asha@example.com");
        rohit = register("Rohit Verma", "rohit@example.com");
        circle = createCircle(asha, "Flat 4B");
        ashaM = jdbc.queryForObject("SELECT id FROM circle_members WHERE circle_id = ?", Long.class, circle);
        rohitM = join(asha, circle, rohit, "Rohit");
        meeraM = addPerson(asha, circle, "Meera");
        base = "/api/v1/circles/" + circle + "/recurring";
    }

    /** Rent of 30,000.00 paid by Asha, split equally among the three. */
    private String rent(String frequency, String startDate, String endDate) {
        return json(
                "{'description':'Rent','amountMinor':3000000,'paidByMemberId':%d,'category':'HOME','splitType':'EQUAL',"
                        + "'participants':[{'memberId':%d},{'memberId':%d},{'memberId':%d}],"
                        + "'frequency':'%s','startDate':'%s','endDate':%s}",
                ashaM, ashaM, rohitM, meeraM, frequency, startDate, endDate == null ? "null" : "\"" + endDate + "\"");
    }

    private long create(Signed who, String body) throws Exception {
        return idOf(as(who, postJson(base, body)).andExpect(status().isCreated()).andReturn());
    }

    private static String withVersion(String body, int version) {
        return body.substring(0, body.length() - 1) + ",\"version\":" + version + "}";
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private List<String> datesOf(long templateId) {
        return jdbc.queryForList(
                "SELECT DATE_FORMAT(expense_date, '%Y-%m-%d') FROM expenses WHERE recurring_id = ? ORDER BY expense_date",
                String.class, templateId);
    }

    private String field(long templateId, String column) {
        return jdbc.queryForObject("SELECT " + column + " FROM recurring_expenses WHERE id = ?", String.class, templateId);
    }

    /** Moves the clock on. Access tokens last 15 minutes, so both people sign in again afterwards. */
    private void daysPass(int days) throws Exception {
        clock.advance(Duration.ofDays(days));
        asha = login("asha@example.com", PASSWORD);
        rohit = login("rohit@example.com", PASSWORD);
    }

    @Nested
    class Creating {

        @Test
        void aTemplateThatStartsTodayCreatesTodaysExpenseStraightAway() throws Exception {
            long id = idOf(as(asha, postJson(base, rent("MONTHLY", "2026-11-25", null)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.description").value("Rent"))
                    .andExpect(jsonPath("$.amountMinor").value(3000000))
                    .andExpect(jsonPath("$.paidBy.displayName").value("Asha Rao"))
                    .andExpect(jsonPath("$.participants", hasSize(3)))
                    .andExpect(jsonPath("$.participants[2].displayName").value("Meera"))
                    .andExpect(jsonPath("$.frequency").value("MONTHLY"))
                    .andExpect(jsonPath("$.startDate").value("2026-11-25"))
                    .andExpect(jsonPath("$.nextRunDate").value("2026-12-25"))
                    .andExpect(jsonPath("$.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.needsAttention").value(false))
                    .andExpect(jsonPath("$.canEdit").value(true))
                    .andReturn());

            assertThat(datesOf(id)).containsExactly("2026-11-25");
            // It is an ordinary expense: it shows in the list, carries its template's id, and moves balances.
            as(rohit, get("/api/v1/circles/" + circle + "/expenses"))
                    .andExpect(jsonPath("$.items[0].description").value("Rent"))
                    .andExpect(jsonPath("$.items[0].recurringId").value(id))
                    .andExpect(jsonPath("$.items[0].yourNetMinor").value(-1000000))
                    .andExpect(jsonPath("$.items[0].createdBy.displayName").value("Asha Rao"));
            as(asha, get("/api/v1/circles/" + circle + "/balances")).andExpect(jsonPath("$.yourNetMinor").value(2000000));
            // The timeline shows the template being set up by Asha and the expense being added by the system.
            as(asha, get("/api/v1/circles/" + circle + "/activity"))
                    .andExpect(jsonPath("$.items[0].type").value("EXPENSE_ADDED"))
                    .andExpect(jsonPath("$.items[0].actor").value((Object) null))
                    .andExpect(jsonPath("$.items[0].details.repeating").value(true))
                    .andExpect(jsonPath("$.items[1].type").value("RECURRING_CREATED"))
                    .andExpect(jsonPath("$.items[1].actor.isYou").value(true))
                    .andExpect(jsonPath("$.items[1].details.frequency").value("MONTHLY"));
        }

        @Test
        void aTemplateThatStartsLaterCreatesNothingUntilItsDay() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-28", null));
            assertThat(datesOf(id)).isEmpty();
            job.run();
            assertThat(datesOf(id)).isEmpty();

            daysPass(3);
            job.run();
            assertThat(datesOf(id)).containsExactly("2026-11-28");
            assertThat(field(id, "next_run_date")).isEqualTo("2026-12-05");
        }

        @Test
        void exactPercentAndSharesTemplatesKeepWhatWasEnteredAndSplitEachOccurrenceWithTheEngine() throws Exception {
            String body = json(
                    "{'description':'Internet','amountMinor':100001,'paidByMemberId':%d,'category':'HOME','splitType':'PERCENT',"
                            + "'participants':[{'memberId':%d,'value':5000},{'memberId':%d,'value':3000},{'memberId':%d,'value':2000}],"
                            + "'frequency':'WEEKLY','startDate':'2026-11-25'}",
                    rohitM, ashaM, rohitM, meeraM);
            long id = idOf(as(rohit, postJson(base, body))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.participants[*].value", contains(5000, 3000, 2000)))
                    .andReturn());

            assertThat(jdbc.queryForList(
                            "SELECT s.share_minor FROM expense_splits s JOIN expenses e ON e.id = s.expense_id"
                                    + " WHERE e.recurring_id = ? ORDER BY s.id",
                            Long.class, id))
                    .containsExactly(50001L, 30000L, 20000L);
        }

        @ParameterizedTest
        @CsvSource(quoteCharacter = '"', value = {
            "\"'startDate':'2026-11-24'\",    startDate",
            "\"'startDate':null\",            startDate",
            "\"'endDate':'2026-11-20'\",      endDate",
            "\"'frequency':null\",            frequency",
            "\"'amountMinor':0\",             amountMinor",
            "\"'description':' '\",           description",
            "\"'paidByMemberId':999999\",     paidByMemberId",
            "\"'category':null\",             category",
        })
        void rejectsInvalidFieldsAndNamesThem(String override, String field) throws Exception {
            String key = override.substring(0, override.indexOf(':')).replace('\'', '"');
            String body = rent("WEEKLY", "2026-11-26", "2026-12-31").replaceFirst(key + ":(\"[^\"]*\"|[^,}]+)", json(override));

            as(asha, postJson(base, body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value(field));
            assertThat(count("SELECT COUNT(*) FROM recurring_expenses")).isZero();
        }

        @Test
        void rejectsASplitThatCouldNeverProduceAValidExpense() throws Exception {
            String badPercent = json(
                    "{'description':'x','amountMinor':1000,'paidByMemberId':%d,'category':'HOME','splitType':'PERCENT',"
                            + "'participants':[{'memberId':%d,'value':5000},{'memberId':%d,'value':4000}],"
                            + "'frequency':'WEEKLY','startDate':'2026-11-26'}",
                    ashaM, ashaM, rohitM);
            as(asha, postJson(base, badPercent))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("SPLIT_INVALID"));
            assertThat(count("SELECT COUNT(*) FROM recurring_expenses")).isZero();
        }
    }

    @Nested
    class TheDailyJob {

        @Test
        void aMonthlyTemplateOnThe31stRunsOnTheLastDayOfShortMonthsAndCatchesUpAfterDowntime() throws Exception {
            long id = create(asha, rent("MONTHLY", "2026-12-31", null));

            // Nothing ran for four months and a bit (as if the server had been off), then the job runs once.
            daysPass(127); // 25 Nov 2026 + 127 days = 1 Apr 2027
            job.run();

            assertThat(datesOf(id)).containsExactly("2026-12-31", "2027-01-31", "2027-02-28", "2027-03-31");
            assertThat(field(id, "next_run_date")).isEqualTo("2027-04-30");
            assertThat(field(id, "status")).isEqualTo("ACTIVE");
            // Each occurrence is a complete expense whose shares add up.
            assertThat(count("SELECT COUNT(*) FROM expenses e WHERE e.recurring_id = ? AND e.amount_minor ="
                            + " (SELECT SUM(s.share_minor) FROM expense_splits s WHERE s.expense_id = e.id)", id))
                    .isEqualTo(4);
        }

        @Test
        void runningItAgainCreatesNoDuplicates() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-25", null));
            daysPass(14);
            job.run();
            job.run();
            job.run();
            assertThat(datesOf(id)).containsExactly("2026-11-25", "2026-12-02", "2026-12-09");
        }

        @Test
        void severalRunsAtTheSameInstantCreateEachOccurrenceOnce() throws Exception {
            long weekly = create(asha, rent("WEEKLY", "2026-11-26", null));
            long monthly = create(rohit, rent("MONTHLY", "2026-11-30", null));
            daysPass(40); // 4 Jan 2027

            Callable<Integer> run = () -> {
                job.run();
                return 0;
            };
            inParallel(6, run);

            assertThat(datesOf(weekly)).containsExactly(
                    "2026-11-26", "2026-12-03", "2026-12-10", "2026-12-17", "2026-12-24", "2026-12-31");
            assertThat(datesOf(monthly)).containsExactly("2026-11-30", "2026-12-30");
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE type = 'EXPENSE_ADDED'")).isEqualTo(8);
        }

        @Test
        void theDatabaseItselfRefusesASecondExpenseForTheSameTemplateAndDate() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-25", null));
            assertThatThrownBy(() -> jdbc.update(
                            "INSERT INTO expenses (circle_id, description, amount_minor, paid_by_member_id, category,"
                                    + " expense_date, split_type, recurring_id, created_by_member_id, created_at, updated_at)"
                                    + " VALUES (?, 'Rent', 3000000, ?, 'HOME', '2026-11-25', 'EQUAL', ?, ?, NOW(6), NOW(6))",
                            circle, ashaM, id, ashaM))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void anEndDateStopsItAndMarksItEnded() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-25", "2026-12-09"));
            daysPass(30);
            job.run();

            assertThat(datesOf(id)).containsExactly("2026-11-25", "2026-12-02", "2026-12-09");
            assertThat(field(id, "status")).isEqualTo("ENDED");
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE type = 'RECURRING_ENDED'")).isEqualTo(1);
            job.run();
            assertThat(datesOf(id)).hasSize(3);
        }

        @Test
        void aTemplateThatStartsAndEndsTodayRunsOnceAndEnds() throws Exception {
            as(asha, postJson(base, rent("WEEKLY", "2026-11-25", "2026-11-25")))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("ENDED"));
            assertThat(count("SELECT COUNT(*) FROM expenses")).isEqualTo(1);
        }

        @Test
        void aPausedTemplateIsLeftAloneAndResumingSkipsWhatWasMissed() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-25", null));
            as(asha, post(base + "/" + id + "/pause"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PAUSED"))
                    .andExpect(jsonPath("$.needsAttention").value(false));

            daysPass(15); // 10 Dec
            job.run();
            assertThat(datesOf(id)).containsExactly("2026-11-25");

            // Resuming continues from the next occurrence on or after today; 2 and 9 Dec are not filled in.
            as(asha, post(base + "/" + id + "/resume"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.nextRunDate").value("2026-12-16"));
            job.run();
            assertThat(datesOf(id)).containsExactly("2026-11-25");
            daysPass(6); // 16 Dec
            job.run();
            assertThat(datesOf(id)).containsExactly("2026-11-25", "2026-12-16");
        }

        @Test
        void resumingOnADueDayCreatesThatDaysExpenseAtOnce() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-25", null));
            as(asha, post(base + "/" + id + "/pause")).andExpect(status().isOk());
            daysPass(7);
            as(asha, post(base + "/" + id + "/resume")).andExpect(jsonPath("$.nextRunDate").value("2026-12-09"));
            assertThat(datesOf(id)).containsExactly("2026-11-25", "2026-12-02");
        }

        @Test
        void aTemplateInADeletedCircleCreatesNothing() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-28", null));
            as(asha, delete("/api/v1/circles/" + circle)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json("{'confirmName':'Flat 4B'}")))
                    .andExpect(status().isNoContent());
            daysPass(10);
            job.run();
            assertThat(datesOf(id)).isEmpty();
        }
    }

    @Nested
    class WhenSomeoneLeaves {

        @Test
        void leavingPausesTheirTemplatesAndFlagsThemAndTheyCannotBeResumedUntilEdited() throws Exception {
            // Starts later, so nobody owes anything yet and Rohit is free to leave.
            long withRohit = create(asha, rent("WEEKLY", "2026-11-28", null));
            long withoutRohit = create(asha, json(
                    "{'description':'Milk','amountMinor':6000,'paidByMemberId':%d,'category':'FOOD','splitType':'EQUAL',"
                            + "'participants':[{'memberId':%d},{'memberId':%d}],'frequency':'WEEKLY','startDate':'2026-11-28'}",
                    ashaM, ashaM, meeraM));

            as(rohit, delete("/api/v1/circles/" + circle + "/members/" + rohitM)).andExpect(status().isNoContent());

            as(asha, get(base))
                    .andExpect(jsonPath("$.items[0].description").value("Milk"))
                    .andExpect(jsonPath("$.items[0].status").value("ACTIVE"))
                    .andExpect(jsonPath("$.items[1].description").value("Rent"))
                    .andExpect(jsonPath("$.items[1].status").value("PAUSED"))
                    .andExpect(jsonPath("$.items[1].needsAttention").value(true));

            daysPass(5);
            job.run();
            assertThat(datesOf(withRohit)).isEmpty();
            assertThat(datesOf(withoutRohit)).containsExactly("2026-11-28");

            as(asha, post(base + "/" + withRohit + "/resume"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("SPLIT_INVALID"));

            // Asha edits it to split between herself and Meera; the flag clears, and it can be resumed.
            int version = Integer.parseInt(field(withRohit, "version"));
            String edited = json(
                    "{'description':'Rent','amountMinor':3000000,'paidByMemberId':%d,'category':'HOME','splitType':'EQUAL',"
                            + "'participants':[{'memberId':%d},{'memberId':%d}],'frequency':'WEEKLY','version':%d}",
                    ashaM, ashaM, meeraM, version);
            as(asha, put(base + "/" + withRohit).contentType(MediaType.APPLICATION_JSON).content(edited))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PAUSED"))
                    .andExpect(jsonPath("$.needsAttention").value(false))
                    .andExpect(jsonPath("$.participants", hasSize(2)));
            as(asha, post(base + "/" + withRohit + "/resume"))
                    .andExpect(jsonPath("$.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.nextRunDate").value("2026-12-05"));
        }

        @Test
        void theJobItselfPausesAndFlagsATemplateWhoseParticipantIsGoneRatherThanGuessANewSplit() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-28", null));
            // Simulates the one case the leave hook cannot see: the row changed underneath the application.
            jdbc.update("UPDATE circle_members SET status = 'REMOVED' WHERE id = ?", meeraM);

            daysPass(20);
            job.run();

            assertThat(datesOf(id)).isEmpty();
            assertThat(field(id, "status")).isEqualTo("PAUSED");
            assertThat(field(id, "needs_attention")).isEqualTo("1");
            as(asha, get("/api/v1/circles/" + circle + "/activity"))
                    .andExpect(jsonPath("$.items[0].type").value("RECURRING_NEEDS_ATTENTION"))
                    .andExpect(jsonPath("$.items[0].actor").value((Object) null))
                    .andExpect(jsonPath("$.items[0].details.description").value("Rent"));
            // Flagged once, not on every run.
            job.run();
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE type = 'RECURRING_NEEDS_ATTENTION'")).isEqualTo(1);
        }

        @Test
        void aPlaceholderNamedOnlyInATemplateIsMarkedRemovedNotDeleted() throws Exception {
            create(asha, rent("WEEKLY", "2026-11-28", null));
            as(asha, delete("/api/v1/circles/" + circle + "/members/" + meeraM)).andExpect(status().isNoContent());
            assertThat(jdbc.queryForObject("SELECT status FROM circle_members WHERE id = ?", String.class, meeraM))
                    .isEqualTo("REMOVED");
            as(asha, get(base)).andExpect(jsonPath("$.items[0].needsAttention").value(true));
        }
    }

    @Nested
    class EditingAndDeleting {

        @Test
        void anEditChangesFutureOccurrencesOnly() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-25", null));
            String dearer = withVersion(rent("WEEKLY", "2026-11-25", null).replace("3000000", "3300000"), 1);
            as(asha, put(base + "/" + id).contentType(MediaType.APPLICATION_JSON).content(dearer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.amountMinor").value(3300000))
                    .andExpect(jsonPath("$.nextRunDate").value("2026-12-02"));

            daysPass(7);
            job.run();
            assertThat(jdbc.queryForList(
                            "SELECT amount_minor FROM expenses WHERE recurring_id = ? ORDER BY expense_date", Long.class, id))
                    .containsExactly(3000000L, 3300000L);
        }

        @Test
        void aStaleOrMissingVersionIsRefused() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-26", null));
            String body = rent("WEEKLY", "2026-11-26", null).replace("Rent", "Changed");
            as(asha, put(base + "/" + id).contentType(MediaType.APPLICATION_JSON).content(withVersion(body, 99)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("CONFLICT_STALE_VERSION"));
            as(asha, put(base + "/" + id).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("version"));
            assertThat(field(id, "description")).isEqualTo("Rent");
        }

        @Test
        void aLaterEndDateBringsAnEndedTemplateBackFromTodayWithoutFillingTheGap() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-25", "2026-11-25"));
            assertThat(field(id, "status")).isEqualTo("ENDED");
            daysPass(20); // 15 Dec

            int version = Integer.parseInt(field(id, "version"));
            as(asha, put(base + "/" + id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(withVersion(rent("WEEKLY", "2026-11-25", "2027-06-30"), version)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.nextRunDate").value("2026-12-16"));
            job.run();
            assertThat(datesOf(id)).containsExactly("2026-11-25");
        }

        @Test
        void deletingATemplateKeepsTheExpensesItCreatedAsOrdinaryExpenses() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-25", null));
            as(asha, delete(base + "/" + id)).andExpect(status().isNoContent());

            assertThat(count("SELECT COUNT(*) FROM recurring_expenses")).isZero();
            assertThat(count("SELECT COUNT(*) FROM recurring_expense_splits")).isZero();
            assertThat(count("SELECT COUNT(*) FROM expenses WHERE description = 'Rent' AND recurring_id IS NULL")).isEqualTo(1);
            as(asha, get("/api/v1/circles/" + circle + "/balances")).andExpect(jsonPath("$.yourNetMinor").value(2000000));
            as(asha, get("/api/v1/circles/" + circle + "/activity"))
                    .andExpect(jsonPath("$.items[0].type").value("RECURRING_DELETED"));
            daysPass(30);
            job.run();
            assertThat(count("SELECT COUNT(*) FROM expenses")).isEqualTo(1);
        }

        @Test
        void movingAGeneratedExpenseToAnotherDateMakesItAnOrdinaryExpenseAndTheScheduleCarriesOn() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-25", null));
            Long expense = jdbc.queryForObject("SELECT id FROM expenses WHERE recurring_id = ?", Long.class, id);
            String moved = json(
                    "{'description':'Rent','amountMinor':3000000,'paidByMemberId':%d,'category':'HOME',"
                            + "'expenseDate':'2026-11-20','splitType':'EQUAL',"
                            + "'participants':[{'memberId':%d},{'memberId':%d},{'memberId':%d}],'version':0}",
                    ashaM, ashaM, rohitM, meeraM);
            as(asha, put("/api/v1/circles/" + circle + "/expenses/" + expense)
                            .contentType(MediaType.APPLICATION_JSON).content(moved))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.recurringId").value((Object) null));

            daysPass(7);
            job.run();
            assertThat(datesOf(id)).containsExactly("2026-12-02");
            assertThat(count("SELECT COUNT(*) FROM expenses")).isEqualTo(2);
        }

        @Test
        void onlyTheCreatorOrAnAdminCanChangePauseResumeOrDeleteAndOutsidersSeeNothing() throws Exception {
            long byAsha = create(asha, rent("WEEKLY", "2026-11-28", null));
            long byRohit = create(rohit, rent("WEEKLY", "2026-11-28", null));
            String body = withVersion(rent("WEEKLY", "2026-11-28", null), 0);

            // Rohit, an ordinary member, cannot touch Asha's; he can manage his own.
            as(rohit, put(base + "/" + byAsha).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
            as(rohit, post(base + "/" + byAsha + "/pause")).andExpect(status().isForbidden());
            as(rohit, post(base + "/" + byAsha + "/resume")).andExpect(status().isForbidden());
            as(rohit, delete(base + "/" + byAsha)).andExpect(status().isForbidden());
            as(rohit, get(base))
                    .andExpect(jsonPath("$.items[0].canEdit").value(true))
                    .andExpect(jsonPath("$.items[1].canEdit").value(false));
            as(rohit, post(base + "/" + byRohit + "/pause")).andExpect(status().isOk());
            // Asha, the admin, can manage Rohit's.
            as(asha, post(base + "/" + byRohit + "/resume")).andExpect(status().isOk());
            as(asha, delete(base + "/" + byRohit)).andExpect(status().isNoContent());

            Signed stranger = register("Stranger", "stranger@example.com");
            as(stranger, get(base)).andExpect(status().isNotFound());
            as(stranger, postJson(base, rent("WEEKLY", "2026-11-28", null))).andExpect(status().isNotFound());
            as(stranger, delete(base + "/" + byAsha)).andExpect(status().isNotFound());
            mvc.perform(get(base)).andExpect(status().isUnauthorized());
            mvc.perform(postJson(base, rent("WEEKLY", "2026-11-28", null))).andExpect(status().isUnauthorized());
            assertThat(count("SELECT COUNT(*) FROM recurring_expenses")).isEqualTo(1);
        }
    }

    @Nested
    class CrossCircleIntegrity {

        private long otherMember;
        private long otherCircle;

        @BeforeEach
        void anotherCircle() throws Exception {
            Signed stranger = register("Stranger", "stranger@example.com");
            otherCircle = createCircle(stranger, "Elsewhere");
            otherMember = jdbc.queryForObject("SELECT id FROM circle_members WHERE circle_id = ?", Long.class, otherCircle);
        }

        @Test
        void aMemberOfAnotherCircleIsRefusedAsPayerOrParticipantAndNothingIsWritten() throws Exception {
            String foreignPayer = rent("WEEKLY", "2026-11-28", null)
                    .replace("\"paidByMemberId\":" + ashaM, "\"paidByMemberId\":" + otherMember);
            as(asha, postJson(base, foreignPayer))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("paidByMemberId"));
            String foreignParticipant = rent("WEEKLY", "2026-11-28", null)
                    .replace("{\"memberId\":" + meeraM + "}", "{\"memberId\":" + otherMember + "}");
            as(asha, postJson(base, foreignParticipant))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("SPLIT_INVALID"));

            long id = create(asha, rent("WEEKLY", "2026-11-28", null));
            as(asha, put(base + "/" + id).contentType(MediaType.APPLICATION_JSON).content(withVersion(foreignParticipant, 0)))
                    .andExpect(status().isBadRequest());
            // A template id from another circle cannot be reached through your own.
            as(asha, delete("/api/v1/circles/" + circle + "/recurring/999999")).andExpect(status().isNotFound());

            assertThat(count("SELECT COUNT(*) FROM recurring_expenses")).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM recurring_expense_splits WHERE member_id = ?", otherMember)).isZero();
        }

        @Test
        void theDatabaseItselfRefusesTemplatesThatMixCircles() throws Exception {
            long id = create(asha, rent("WEEKLY", "2026-11-28", null));
            String insert = "INSERT INTO recurring_expenses (circle_id, description, amount_minor, paid_by_member_id, category,"
                    + " split_type, frequency, start_date, next_run_date, status, created_by_member_id, created_at, updated_at)"
                    + " VALUES (?, 'x', ?, ?, 'HOME', 'EQUAL', ?, '2026-12-01', '2026-12-01', 'ACTIVE', ?, NOW(6), NOW(6))";

            assertThatThrownBy(() -> jdbc.update(insert, circle, 100, otherMember, "WEEKLY", ashaM))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> jdbc.update(insert, circle, 100, ashaM, "WEEKLY", otherMember))
                    .isInstanceOf(DataIntegrityViolationException.class);
            // A share for a member of another circle, and a share that claims a different circle from its template.
            assertThatThrownBy(() -> jdbc.update(
                            "INSERT INTO recurring_expense_splits (recurring_id, circle_id, member_id) VALUES (?, ?, ?)",
                            id, circle, otherMember))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> jdbc.update(
                            "INSERT INTO recurring_expense_splits (recurring_id, circle_id, member_id) VALUES (?, ?, ?)",
                            id, otherCircle, otherMember))
                    .isInstanceOf(DataIntegrityViolationException.class);
            // And the value rules hold at the database too.
            assertThatThrownBy(() -> jdbc.update(insert, circle, 0, ashaM, "WEEKLY", ashaM))
                    .isInstanceOf(DataAccessException.class)
                    .hasMessageContaining("ck_recurring_amount");
            assertThatThrownBy(() -> jdbc.update(insert, circle, 100, ashaM, "DAILY", ashaM))
                    .isInstanceOf(DataAccessException.class)
                    .hasMessageContaining("ck_recurring_frequency");
        }
    }
}
