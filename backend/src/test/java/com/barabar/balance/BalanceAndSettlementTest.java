package com.barabar.balance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Balances and settlements through the API, against MySQL. */
class BalanceAndSettlementTest extends IntegrationTest {

    private Signed asha;
    private Signed rohit;
    private long circle;
    private long ashaM;
    private long rohitM;
    /** A placeholder: in the circle by name, with no account. */
    private long meeraM;
    private String expenses;
    private String settlements;
    private String balances;

    @BeforeEach
    void setUp() throws Exception {
        asha = register("Asha Rao", "asha@example.com");
        rohit = register("Rohit Verma", "rohit@example.com");
        circle = createCircle(asha, "Goa 2026");
        ashaM = jdbc.queryForObject("SELECT id FROM circle_members WHERE circle_id = ?", Long.class, circle);
        rohitM = join(asha, circle, rohit, "Rohit");
        meeraM = addPerson(asha, circle, "Meera");
        expenses = "/api/v1/circles/" + circle + "/expenses";
        settlements = "/api/v1/circles/" + circle + "/settlements";
        balances = "/api/v1/circles/" + circle + "/balances";
    }

    // ---- Building requests ----

    private MockHttpServletRequestBuilder withKey(MockHttpServletRequestBuilder request) {
        return request.header("Idempotency-Key", UUID.randomUUID().toString());
    }

    /** An expense one person paid, split equally among the people listed. */
    private void spend(Signed who, long payer, long amount, long... among) throws Exception {
        StringBuilder people = new StringBuilder();
        for (long id : among) {
            people.append(people.isEmpty() ? "" : ",").append("{'memberId':").append(id).append("}");
        }
        as(who, withKey(postJson(expenses, json(
                        "{'description':'Shared cost','amountMinor':%d,'paidByMemberId':%d,'category':'FOOD',"
                                + "'expenseDate':'2026-11-25','splitType':'EQUAL','participants':[%s]}",
                        amount, payer, people))))
                .andExpect(status().isCreated());
    }

    private static String payment(long from, long to, long amount) {
        return json("{'fromMemberId':%d,'toMemberId':%d,'amountMinor':%d,'settledOn':'2026-11-25'}", from, to, amount);
    }

    private long settle(Signed who, long from, long to, long amount) throws Exception {
        return idOf(as(who, withKey(postJson(settlements, payment(from, to, amount))))
                .andExpect(status().isCreated())
                .andReturn());
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private long net(long memberId) throws Exception {
        String body = as(asha, get(balances)).andReturn().getResponse().getContentAsString();
        List<Number> found = JsonPath.read(body, "$.members[?(@.memberId == " + memberId + ")].netMinor");
        return found.isEmpty() ? 0 : found.get(0).longValue();
    }

    /**
     * Asha paid 300.00 for all three; Rohit paid 300.00 for Meera alone.
     * Net: Asha +200.00, Rohit +200.00, Meera -400.00.
     */
    private void triangle() throws Exception {
        spend(asha, ashaM, 30000, ashaM, rohitM, meeraM);
        spend(rohit, rohitM, 30000, meeraM);
    }

    @Nested
    class Balances {

        @Test
        void aNewCircleHasEveryoneAtZeroAndNothingToPay() throws Exception {
            as(asha, get(balances))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.currency").value("INR"))
                    .andExpect(jsonPath("$.simplifyDebts").value(true))
                    .andExpect(jsonPath("$.mode").value("SIMPLIFIED"))
                    .andExpect(jsonPath("$.members.length()").value(3))
                    .andExpect(jsonPath("$.members[0].displayName").value("Asha Rao"))
                    .andExpect(jsonPath("$.members[0].netMinor").value(0))
                    .andExpect(jsonPath("$.members[2].active").value(true))
                    .andExpect(jsonPath("$.debts.length()").value(0))
                    .andExpect(jsonPath("$.yourNetMinor").value(0));
        }

        @Test
        void netBalancesFollowTheExpensesAndTheSimplifiedPaymentsSettleThem() throws Exception {
            triangle();

            as(rohit, get(balances))
                    .andExpect(jsonPath("$.members[0].netMinor").value(20000))
                    .andExpect(jsonPath("$.members[1].netMinor").value(20000))
                    .andExpect(jsonPath("$.members[2].netMinor").value(-40000))
                    .andExpect(jsonPath("$.yourNetMinor").value(20000))
                    // Two payments instead of three: Meera pays each of the others directly.
                    .andExpect(jsonPath("$.debts.length()").value(2))
                    .andExpect(jsonPath("$.debts[0].from.displayName").value("Meera"))
                    .andExpect(jsonPath("$.debts[0].to.id").value(ashaM))
                    .andExpect(jsonPath("$.debts[0].amountMinor").value(20000))
                    .andExpect(jsonPath("$.debts[0].involvesYou").value(false))
                    .andExpect(jsonPath("$.debts[1].to.id").value(rohitM))
                    .andExpect(jsonPath("$.debts[1].amountMinor").value(20000))
                    .andExpect(jsonPath("$.debts[1].involvesYou").value(true));
        }

        @Test
        void pairwiseModeShowsEachDirectDebtAndTheSameNetBalances() throws Exception {
            triangle();

            as(asha, get(balances).param("mode", "pairwise"))
                    .andExpect(jsonPath("$.mode").value("PAIRWISE"))
                    // The circle's own setting is reported unchanged.
                    .andExpect(jsonPath("$.simplifyDebts").value(true))
                    .andExpect(jsonPath("$.members[0].netMinor").value(20000))
                    .andExpect(jsonPath("$.members[1].netMinor").value(20000))
                    .andExpect(jsonPath("$.members[2].netMinor").value(-40000))
                    .andExpect(jsonPath("$.debts.length()").value(3))
                    .andExpect(jsonPath("$.debts[0].from.id").value(meeraM))
                    .andExpect(jsonPath("$.debts[0].to.id").value(rohitM))
                    .andExpect(jsonPath("$.debts[0].amountMinor").value(30000))
                    .andExpect(jsonPath("$.debts[1].from.id").value(rohitM))
                    .andExpect(jsonPath("$.debts[1].to.id").value(ashaM))
                    .andExpect(jsonPath("$.debts[1].amountMinor").value(10000))
                    .andExpect(jsonPath("$.debts[2].from.id").value(meeraM))
                    .andExpect(jsonPath("$.debts[2].to.id").value(ashaM))
                    .andExpect(jsonPath("$.debts[2].amountMinor").value(10000));
            as(asha, get(balances).param("mode", "simplified")).andExpect(jsonPath("$.debts.length()").value(2));
            as(asha, get(balances).param("mode", "cheapest"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("mode"));
        }

        @Test
        void theCirclesSettingDecidesTheDefaultModeAndOnlyAnAdminCanChangeIt() throws Exception {
            triangle();
            String circlePath = "/api/v1/circles/" + circle;
            String body = json("{'simplifyDebts':false,'version':0}");

            as(rohit, patch(circlePath).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
            as(asha, get(balances)).andExpect(jsonPath("$.mode").value("SIMPLIFIED"));

            as(asha, patch(circlePath).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.simplifyDebts").value(false));
            as(rohit, get(balances))
                    .andExpect(jsonPath("$.simplifyDebts").value(false))
                    .andExpect(jsonPath("$.mode").value("PAIRWISE"))
                    .andExpect(jsonPath("$.debts.length()").value(3));
        }

        @Test
        void aDeletedExpenseNoLongerCounts() throws Exception {
            triangle();
            Long id = jdbc.queryForObject("SELECT MAX(id) FROM expenses", Long.class);
            as(rohit, delete(expenses + "/" + id)).andExpect(status().isNoContent());

            as(asha, get(balances))
                    .andExpect(jsonPath("$.members[0].netMinor").value(20000))
                    .andExpect(jsonPath("$.members[1].netMinor").value(-10000))
                    .andExpect(jsonPath("$.members[2].netMinor").value(-10000))
                    .andExpect(jsonPath("$.debts.length()").value(2));
        }

        @Test
        void outsidersGet404AndAnonymousCallersGet401() throws Exception {
            Signed stranger = register("Stranger", "stranger@example.com");
            as(stranger, get(balances)).andExpect(status().isNotFound());
            as(stranger, get(settlements)).andExpect(status().isNotFound());
            as(stranger, withKey(postJson(settlements, payment(rohitM, ashaM, 100)))).andExpect(status().isNotFound());
            mvc.perform(get(balances)).andExpect(status().isUnauthorized());
            mvc.perform(get(settlements)).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    class SettlingUp {

        @Test
        void recordingEachSuggestedPaymentBringsEveryoneToZero() throws Exception {
            triangle();
            // Read the suggestions and record them exactly as given, as the settle-up screen does.
            String body = as(asha, get(balances)).andReturn().getResponse().getContentAsString();
            List<Map<String, Object>> debts = JsonPath.read(body, "$.debts");
            assertThat(debts).hasSize(2);
            for (Map<String, Object> debt : debts) {
                long from = ((Number) JsonPath.read(debt, "$.from.id")).longValue();
                long to = ((Number) JsonPath.read(debt, "$.to.id")).longValue();
                long amount = ((Number) debt.get("amountMinor")).longValue();
                settle(asha, from, to, amount);
            }

            for (String mode : List.of("simplified", "pairwise")) {
                as(rohit, get(balances).param("mode", mode))
                        .andExpect(jsonPath("$.members[0].netMinor").value(0))
                        .andExpect(jsonPath("$.members[1].netMinor").value(0))
                        .andExpect(jsonPath("$.members[2].netMinor").value(0))
                        .andExpect(jsonPath("$.yourNetMinor").value(0));
            }
            as(rohit, get(balances)).andExpect(jsonPath("$.debts.length()").value(0));
            as(asha, get("/api/v1/circles/" + circle)).andExpect(jsonPath("$.yourNetMinor").value(0));
        }

        @Test
        void aSettlementIsReturnedInFullAndWrittenToTheActivityLog() throws Exception {
            triangle();
            as(asha, withKey(postJson(settlements, json(
                            "{'fromMemberId':%d,'toMemberId':%d,'amountMinor':20000,'settledOn':'2026-11-24','note':'  UPI  '}",
                            meeraM, ashaM))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.circleId").value(circle))
                    .andExpect(jsonPath("$.from.displayName").value("Meera"))
                    .andExpect(jsonPath("$.to.displayName").value("Asha Rao"))
                    .andExpect(jsonPath("$.amountMinor").value(20000))
                    .andExpect(jsonPath("$.settledOn").value("2026-11-24"))
                    .andExpect(jsonPath("$.note").value("UPI"))
                    .andExpect(jsonPath("$.createdBy.id").value(ashaM))
                    .andExpect(jsonPath("$.canDelete").value(true));

            assertThat(net(ashaM)).isZero();
            assertThat(net(meeraM)).isEqualTo(-20000);
            assertThat(jdbc.queryForObject(
                            "SELECT JSON_UNQUOTE(JSON_EXTRACT(details, '$.from')) FROM activity_logs"
                                    + " WHERE type = 'SETTLEMENT_RECORDED' AND entity_type = 'SETTLEMENT'",
                            String.class))
                    .isEqualTo("Meera");
        }

        @Test
        void payingPartOfADebtLeavesTheRestAndPayingTooMuchReversesIt() throws Exception {
            spend(asha, ashaM, 20000, ashaM, rohitM);

            settle(rohit, rohitM, ashaM, 4000);
            as(rohit, get(balances))
                    .andExpect(jsonPath("$.yourNetMinor").value(-6000))
                    .andExpect(jsonPath("$.debts[0].amountMinor").value(6000));

            // Paying more than is owed is allowed: Asha now owes Rohit the difference.
            settle(rohit, rohitM, ashaM, 9000);
            for (String mode : List.of("simplified", "pairwise")) {
                as(rohit, get(balances).param("mode", mode))
                        .andExpect(jsonPath("$.yourNetMinor").value(3000))
                        .andExpect(jsonPath("$.debts.length()").value(1))
                        .andExpect(jsonPath("$.debts[0].from.id").value(ashaM))
                        .andExpect(jsonPath("$.debts[0].to.id").value(rohitM))
                        .andExpect(jsonPath("$.debts[0].amountMinor").value(3000));
            }
        }

        @Test
        void aPaymentBetweenPeopleWithNoDirectDebtShowsAsAReverseDebtInPairwiseModeOnly() throws Exception {
            triangle();
            // Simplified says Meera pays Asha 200.00, but directly Meera owes Asha only 100.00.
            settle(asha, meeraM, ashaM, 20000);

            as(asha, get(balances).param("mode", "simplified"))
                    .andExpect(jsonPath("$.debts.length()").value(1))
                    .andExpect(jsonPath("$.debts[0].from.id").value(meeraM))
                    .andExpect(jsonPath("$.debts[0].to.id").value(rohitM))
                    .andExpect(jsonPath("$.debts[0].amountMinor").value(20000));
            as(asha, get(balances).param("mode", "pairwise"))
                    .andExpect(jsonPath("$.debts.length()").value(3))
                    .andExpect(jsonPath("$.debts[0].amountMinor").value(30000))
                    // The extra 100.00 Meera paid Asha comes back as Asha owing Meera.
                    .andExpect(jsonPath("$.debts[1].from.id").value(ashaM))
                    .andExpect(jsonPath("$.debts[1].to.id").value(meeraM))
                    .andExpect(jsonPath("$.debts[1].amountMinor").value(10000))
                    .andExpect(jsonPath("$.debts[2].from.id").value(rohitM))
                    .andExpect(jsonPath("$.debts[2].to.id").value(ashaM))
                    .andExpect(jsonPath("$.debts[2].amountMinor").value(10000));
            // Either way the net balances are the same.
            assertThat(net(ashaM)).isZero();
            assertThat(net(rohitM)).isEqualTo(20000);
            assertThat(net(meeraM)).isEqualTo(-20000);
        }

        @Test
        void listsSettlementsNewestFirstInPages() throws Exception {
            for (int day = 1; day <= 3; day++) {
                as(asha, withKey(postJson(
                                settlements, payment(rohitM, ashaM, 100L * day).replace("2026-11-25", "2026-11-0" + day))))
                        .andExpect(status().isCreated());
            }
            as(rohit, get(settlements).param("size", "2"))
                    .andExpect(jsonPath("$.items.length()").value(2))
                    .andExpect(jsonPath("$.items[0].amountMinor").value(300))
                    .andExpect(jsonPath("$.items[1].amountMinor").value(200))
                    // Asha recorded them, so Rohit, who is not an admin, cannot delete them.
                    .andExpect(jsonPath("$.items[0].canDelete").value(false))
                    .andExpect(jsonPath("$.totalItems").value(3))
                    .andExpect(jsonPath("$.totalPages").value(2));
            as(asha, get(settlements).param("size", "100000"))
                    .andExpect(jsonPath("$.size").value(100))
                    .andExpect(jsonPath("$.items[0].canDelete").value(true));
        }
    }

    @Nested
    class RulesForRecording {

        @Test
        void aMemberCanRecordAPaymentTheyMadeOrReceivedButNotOneBetweenTwoOthers() throws Exception {
            Signed kabir = register("Kabir Shah", "kabir@example.com");
            long kabirM = join(asha, circle, kabir, "Kabir");

            // Rohit as the payer, then as the receiver (Meera has no account to record it herself).
            settle(rohit, rohitM, ashaM, 100);
            settle(rohit, meeraM, rohitM, 100);
            // Between two other people: refused for a member, allowed for an admin.
            as(rohit, withKey(postJson(settlements, payment(kabirM, ashaM, 100))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            settle(asha, kabirM, rohitM, 100);

            assertThat(count("SELECT COUNT(*) FROM settlements")).isEqualTo(3);
        }

        @ParameterizedTest
        @CsvSource(quoteCharacter = '"', value = {
            "\"'amountMinor':0\",                amountMinor",
            "\"'amountMinor':-5\",               amountMinor",
            "\"'amountMinor':10000000001\",      amountMinor",
            "\"'amountMinor':null\",             amountMinor",
            "\"'settledOn':'2026-11-27'\",       settledOn",
            "\"'settledOn':'1999-12-31'\",       settledOn",
            "\"'settledOn':null\",               settledOn",
            "\"'fromMemberId':null\",            fromMemberId",
            "\"'toMemberId':null\",              toMemberId",
            "\"'fromMemberId':999999\",          fromMemberId",
            "\"'toMemberId':999999\",            toMemberId",
        })
        void rejectsInvalidFieldsAndNamesThem(String override, String field) throws Exception {
            String key = override.substring(0, override.indexOf(':'));
            String valid = payment(rohitM, ashaM, 100);
            // Replace the one field under test in an otherwise valid body.
            String body = valid.replaceFirst(key.replace('\'', '"') + ":[^,}]+", json(override));

            as(rohit, withKey(postJson(settlements, body)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value(field));
            assertThat(count("SELECT COUNT(*) FROM settlements")).isZero();
        }

        @Test
        void rejectsPayingYourselfAndANoteThatIsTooLong() throws Exception {
            as(rohit, withKey(postJson(settlements, payment(rohitM, rohitM, 100))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("toMemberId"))
                    .andExpect(jsonPath("$.fieldErrors[0].message").value("Choose two different people."));
            String longNote = payment(rohitM, ashaM, 100).replace("}", ",\"note\":\"" + "x".repeat(201) + "\"}");
            as(rohit, withKey(postJson(settlements, longNote)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("note"));
            assertThat(count("SELECT COUNT(*) FROM settlements")).isZero();
        }

        @Test
        void tomorrowIsAllowedForPeopleAheadOfTheServerClock() throws Exception {
            as(rohit, withKey(postJson(settlements, payment(rohitM, ashaM, 100).replace("2026-11-25", "2026-11-26"))))
                    .andExpect(status().isCreated());
        }

        @Test
        void aRepeatedKeyReturnsTheFirstSettlementInsteadOfRecordingAnother() throws Exception {
            String key = UUID.randomUUID().toString();
            long first = idOf(as(rohit, postJson(settlements, payment(rohitM, ashaM, 500)).header("Idempotency-Key", key))
                    .andExpect(status().isCreated())
                    .andReturn());
            // Same key, different body: the original comes back and nothing new is written.
            as(rohit, postJson(settlements, payment(rohitM, ashaM, 999)).header("Idempotency-Key", key.toUpperCase()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(first))
                    .andExpect(jsonPath("$.amountMinor").value(500));
            assertThat(count("SELECT COUNT(*) FROM settlements")).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE type = 'SETTLEMENT_RECORDED'")).isEqualTo(1);
        }

        @Test
        void theKeyIsRequiredAndMustBeAUuid() throws Exception {
            as(rohit, postJson(settlements, payment(rohitM, ashaM, 500)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
            as(rohit, postJson(settlements, payment(rohitM, ashaM, 500)).header("Idempotency-Key", "not-a-uuid"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            assertThat(count("SELECT COUNT(*) FROM settlements")).isZero();
        }

        @Test
        void aDoubleClickSentAtTheSameInstantStillRecordsOnePayment() throws Exception {
            String key = UUID.randomUUID().toString();
            String body = payment(rohitM, ashaM, 500);
            List<Integer> statuses = inParallel(8, () -> as(rohit, postJson(settlements, body).header("Idempotency-Key", key))
                    .andReturn().getResponse().getStatus());

            assertThat(statuses).containsOnly(200, 201);
            assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM settlements")).isEqualTo(1);
            assertThat(net(ashaM)).isEqualTo(-500);
        }
    }

    @Nested
    class Deleting {

        @Test
        void aDeletedSettlementLeavesTheListAndTheBalancesAndCanBeRestored() throws Exception {
            spend(asha, ashaM, 20000, ashaM, rohitM);
            long id = settle(rohit, rohitM, ashaM, 10000);
            assertThat(net(rohitM)).isZero();

            as(rohit, delete(settlements + "/" + id)).andExpect(status().isNoContent());
            assertThat(net(rohitM)).isEqualTo(-10000);
            as(rohit, get(settlements)).andExpect(jsonPath("$.items.length()").value(0));
            // Deleting it twice finds nothing the second time.
            as(rohit, delete(settlements + "/" + id)).andExpect(status().isNotFound());

            as(rohit, post(settlements + "/" + id + "/restore"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id))
                    .andExpect(jsonPath("$.amountMinor").value(10000));
            assertThat(net(rohitM)).isZero();
            as(rohit, get(settlements)).andExpect(jsonPath("$.items.length()").value(1));
            // Only a deleted settlement can be restored.
            as(rohit, post(settlements + "/" + id + "/restore")).andExpect(status().isNotFound());

            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE type = 'SETTLEMENT_DELETED'")).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE type = 'SETTLEMENT_RESTORED'")).isEqualTo(1);
        }

        @Test
        void onlyTheCreatorOrAnAdminCanDeleteOrRestore() throws Exception {
            Signed kabir = register("Kabir Shah", "kabir@example.com");
            long kabirM = join(asha, circle, kabir, "Kabir");
            long byRohit = settle(rohit, rohitM, kabirM, 100);

            // Kabir received it but did not record it.
            as(kabir, delete(settlements + "/" + byRohit)).andExpect(status().isForbidden());
            assertThat(count("SELECT COUNT(*) FROM settlements WHERE deleted_at IS NULL")).isEqualTo(1);

            as(asha, delete(settlements + "/" + byRohit)).andExpect(status().isNoContent());
            as(kabir, post(settlements + "/" + byRohit + "/restore")).andExpect(status().isForbidden());
            as(rohit, post(settlements + "/" + byRohit + "/restore")).andExpect(status().isOk());
        }

        @Test
        void aSettlementIdFromAnotherCircleCannotBeReachedThroughYourOwn() throws Exception {
            long ours = settle(rohit, rohitM, ashaM, 100);
            // Rohit is an admin of a circle of his own, and tries to use that to reach ours.
            long his = createCircle(rohit, "Rohit solo");

            as(rohit, delete("/api/v1/circles/" + his + "/settlements/" + ours)).andExpect(status().isNotFound());
            as(rohit, post("/api/v1/circles/" + his + "/settlements/" + ours + "/restore")).andExpect(status().isNotFound());
            assertThat(count("SELECT COUNT(*) FROM settlements WHERE deleted_at IS NULL")).isEqualTo(1);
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
        void aMemberOfAnotherCircleIsRefusedAsPayerOrReceiverAndNothingIsWritten() throws Exception {
            as(asha, withKey(postJson(settlements, payment(otherMember, ashaM, 100))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("fromMemberId"));
            as(asha, withKey(postJson(settlements, payment(ashaM, otherMember, 100))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("toMemberId"));

            assertThat(count("SELECT COUNT(*) FROM settlements")).isZero();
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE type = 'SETTLEMENT_RECORDED'")).isZero();
        }

        @Test
        void theDatabaseItselfRefusesSettlementsThatMixCircles() {
            String insert = "INSERT INTO settlements (circle_id, from_member_id, to_member_id, amount_minor, settled_on,"
                    + " created_by_member_id, created_at) VALUES (?, ?, ?, ?, '2026-11-25', ?, NOW(6))";

            // Payer, receiver and creator from another circle, one at a time.
            assertThatThrownBy(() -> jdbc.update(insert, circle, otherMember, ashaM, 100, ashaM))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> jdbc.update(insert, circle, ashaM, otherMember, 100, ashaM))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> jdbc.update(insert, circle, ashaM, rohitM, 100, otherMember))
                    .isInstanceOf(DataIntegrityViolationException.class);
            // Our members recorded under the other circle's id.
            assertThatThrownBy(() -> jdbc.update(insert, otherCircle, ashaM, rohitM, 100, ashaM))
                    .isInstanceOf(DataIntegrityViolationException.class);
            // And the amount and "two different people" rules hold at the database too.
            assertThatThrownBy(() -> jdbc.update(insert, circle, ashaM, rohitM, 0, ashaM))
                    .isInstanceOf(DataAccessException.class)
                    .hasMessageContaining("ck_settlements_amount");
            assertThatThrownBy(() -> jdbc.update(insert, circle, ashaM, ashaM, 100, ashaM))
                    .isInstanceOf(DataAccessException.class)
                    .hasMessageContaining("ck_settlements_parties");

            assertThat(count("SELECT COUNT(*) FROM settlements")).isZero();
        }
    }

    @Nested
    class LeavingAndRemoval {

        @Test
        void someoneWhoOwesCannotLeaveUntilTheySettleAndThenTheyCan() throws Exception {
            spend(asha, ashaM, 20000, ashaM, rohitM);
            String rohitPath = "/api/v1/circles/" + circle + "/members/" + rohitM;

            as(rohit, delete(rohitPath))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("BALANCE_NOT_ZERO"));
            // Part of the way is not enough.
            settle(rohit, rohitM, ashaM, 9999);
            as(rohit, delete(rohitPath)).andExpect(status().isConflict());

            settle(rohit, rohitM, ashaM, 1);
            as(rohit, delete(rohitPath)).andExpect(status().isNoContent());
            assertThat(jdbc.queryForObject("SELECT status FROM circle_members WHERE id = ?", String.class, rohitM))
                    .isEqualTo("LEFT");
            // He is settled, so he no longer appears among the balances.
            as(asha, get(balances)).andExpect(jsonPath("$.members.length()").value(2));
        }

        @Test
        void someoneWhoIsOwedCannotBeRemovedEither() throws Exception {
            spend(asha, meeraM, 20000, ashaM, meeraM);
            as(asha, delete("/api/v1/circles/" + circle + "/members/" + meeraM))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("BALANCE_NOT_ZERO"));
        }

        @Test
        void aPlaceholderNamedOnlyInSettlementsIsMarkedRemovedNotDeleted() throws Exception {
            // Meera paid Asha and was paid back, then the second payment was deleted and re-recorded:
            // she is at zero, but live and deleted settlements both still name her.
            settle(asha, meeraM, ashaM, 500);
            long wrong = settle(asha, ashaM, meeraM, 500);
            as(asha, delete(settlements + "/" + wrong)).andExpect(status().isNoContent());
            settle(asha, ashaM, meeraM, 500);

            as(asha, delete("/api/v1/circles/" + circle + "/members/" + meeraM)).andExpect(status().isNoContent());

            assertThat(jdbc.queryForObject("SELECT status FROM circle_members WHERE id = ?", String.class, meeraM))
                    .isEqualTo("REMOVED");
            as(asha, get(settlements)).andExpect(jsonPath("$.items[0].to.displayName").value("Meera"));
        }

        @Test
        void aBalanceLeftBehindBySomeoneWhoHasGoneIsShownAndCanStillBeSettled() throws Exception {
            // Meera is in an expense, pays her share, and is removed at zero.
            spend(asha, ashaM, 20000, ashaM, meeraM);
            long paid = settle(asha, meeraM, ashaM, 10000);
            as(asha, delete("/api/v1/circles/" + circle + "/members/" + meeraM)).andExpect(status().isNoContent());
            // Then the record of her payment is deleted, so the ledger shows her owing again.
            as(asha, delete(settlements + "/" + paid)).andExpect(status().isNoContent());

            as(asha, get(balances))
                    .andExpect(jsonPath("$.members.length()").value(3))
                    .andExpect(jsonPath("$.members[2].displayName").value("Meera"))
                    .andExpect(jsonPath("$.members[2].active").value(false))
                    .andExpect(jsonPath("$.members[2].netMinor").value(-10000))
                    .andExpect(jsonPath("$.debts[0].from.id").value(meeraM));

            settle(asha, meeraM, ashaM, 10000);
            as(asha, get(balances))
                    .andExpect(jsonPath("$.members.length()").value(2))
                    .andExpect(jsonPath("$.debts.length()").value(0));
        }

        /**
         * Rohit leaves at the same instant Asha saves an expense that includes him. Whichever
         * request takes the circle's lock first wins and the other is refused: he can never
         * end up outside the circle with a share to pay.
         */
        @Test
        void leavingCannotSlipPastAnExpenseBeingSavedAtTheSameInstant() throws Exception {
            String memberPath = "/api/v1/circles/" + circle + "/members/" + rohitM;
            String expense = json(
                    "{'description':'Race','amountMinor':20000,'paidByMemberId':%d,'category':'FOOD',"
                            + "'expenseDate':'2026-11-25','splitType':'EQUAL','participants':[{'memberId':%d},{'memberId':%d}]}",
                    ashaM, ashaM, rohitM);

            for (int round = 0; round < 6; round++) {
                List<Callable<Integer>> both = List.of(
                        () -> as(rohit, delete(memberPath)).andReturn().getResponse().getStatus(),
                        () -> as(asha, withKey(postJson(expenses, expense))).andReturn().getResponse().getStatus());
                List<Integer> statuses = inParallel(both);
                int left = statuses.get(0);
                int saved = statuses.get(1);

                String status = jdbc.queryForObject("SELECT status FROM circle_members WHERE id = ?", String.class, rohitM);
                long owed = jdbc.queryForObject(
                        "SELECT COALESCE(SUM(s.share_minor), 0) FROM expense_splits s JOIN expenses e ON e.id = s.expense_id"
                                + " WHERE s.member_id = ? AND e.deleted_at IS NULL",
                        Long.class, rohitM);
                if (left == 204) {
                    // He left first: the expense was refused and he owes nothing.
                    assertThat(saved).isEqualTo(400);
                    assertThat(status).isEqualTo("LEFT");
                    assertThat(owed).isZero();
                } else {
                    // The expense was saved first: he owes his share and was not allowed to leave.
                    assertThat(left).isEqualTo(409);
                    assertThat(saved).isEqualTo(201);
                    assertThat(status).isEqualTo("ACTIVE");
                    assertThat(owed).isEqualTo(10000);
                }

                // Put things back for the next round.
                jdbc.update("DELETE FROM expense_splits");
                jdbc.update("DELETE FROM expenses");
                jdbc.update("UPDATE circle_members SET status = 'ACTIVE', left_at = NULL WHERE id = ?", rohitM);
            }
        }
    }
}
