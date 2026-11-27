package com.barabar.expense;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.support.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Expenses through the API, against MySQL. */
class ExpenseTest extends IntegrationTest {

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
        circle = createCircle(asha, "Goa 2026");
        ashaM = jdbc.queryForObject("SELECT id FROM circle_members WHERE circle_id = ?", Long.class, circle);
        rohitM = join(asha, circle, rohit, "Rohit");
        meeraM = addPerson(asha, circle, "Meera");
        base = "/api/v1/circles/" + circle + "/expenses";
    }

    private static String people(Object... idsAndValues) {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < idsAndValues.length; i += 2) {
            parts.add("{'memberId':" + idsAndValues[i] + ",'value':" + idsAndValues[i + 1] + "}");
        }
        return "[" + String.join(",", parts) + "]";
    }

    private static String body(String description, long amount, long payer, String type, String participants) {
        return json(
                "{'description':'%s','amountMinor':%d,'paidByMemberId':%d,'category':'FOOD',"
                        + "'expenseDate':'2026-11-25','splitType':'%s','participants':%s}",
                description, amount, payer, type, participants);
    }

    private String equalAmongAll(String description, long amount, long payer) {
        return body(description, amount, payer, "EQUAL", people(ashaM, null, rohitM, null, meeraM, null));
    }

    private MockHttpServletRequestBuilder create(String path, String body) {
        return postJson(path, body).header("Idempotency-Key", UUID.randomUUID().toString());
    }

    private long add(Signed who, String body) throws Exception {
        return idOf(as(who, create(base, body)).andExpect(status().isCreated()).andReturn());
    }

    private MockHttpServletRequestBuilder putJson(String path, String body) {
        return put(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static String withVersion(String body, int version) {
        return body.substring(0, body.length() - 1) + ",\"version\":" + version + "}";
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Nested
    class Creating {

        @Test
        void anEqualSplitGivesEachPersonTheirShareAndTellsTheCallerWhatTheyLent() throws Exception {
            as(asha, create(base, equalAmongAll("Dinner at the shack", 480000, ashaM)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.description").value("Dinner at the shack"))
                    .andExpect(jsonPath("$.amountMinor").value(480000))
                    .andExpect(jsonPath("$.paidBy.id").value(ashaM))
                    .andExpect(jsonPath("$.paidBy.displayName").value("Asha Rao"))
                    .andExpect(jsonPath("$.category").value("FOOD"))
                    .andExpect(jsonPath("$.expenseDate").value("2026-11-25"))
                    .andExpect(jsonPath("$.splitType").value("EQUAL"))
                    .andExpect(jsonPath("$.splits.length()").value(3))
                    .andExpect(jsonPath("$.splits[0].shareMinor").value(160000))
                    .andExpect(jsonPath("$.splits[2].displayName").value("Meera"))
                    .andExpect(jsonPath("$.yourShareMinor").value(160000))
                    .andExpect(jsonPath("$.yourNetMinor").value(320000))
                    .andExpect(jsonPath("$.createdBy.displayName").value("Asha Rao"))
                    .andExpect(jsonPath("$.canEdit").value(true))
                    .andExpect(jsonPath("$.version").value(0))
                    .andExpect(jsonPath("$.deletedAt").value((Object) null));
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE type = 'EXPENSE_ADDED'")).isEqualTo(1);
        }

        @Test
        void anAmountThatDoesNotDivideIsSharedToThePaisa() throws Exception {
            long id = add(asha, equalAmongAll("Tea", 10000, ashaM));
            as(rohit, get(base + "/" + id))
                    .andExpect(jsonPath("$.splits[0].shareMinor").value(3334))
                    .andExpect(jsonPath("$.splits[1].shareMinor").value(3333))
                    .andExpect(jsonPath("$.splits[2].shareMinor").value(3333))
                    // Rohit did not pay: he borrowed his share.
                    .andExpect(jsonPath("$.yourShareMinor").value(3333))
                    .andExpect(jsonPath("$.yourNetMinor").value(-3333))
                    .andExpect(jsonPath("$.canEdit").value(false));
            assertThat(jdbc.queryForObject(
                            "SELECT SUM(share_minor) FROM expense_splits WHERE expense_id = ?", Long.class, id))
                    .isEqualTo(10000L);
        }

        @Test
        void exactPercentAndSharesSplitsAreComputedAndRememberWhatWasEntered() throws Exception {
            as(asha, create(base, body("Exact", 100000, ashaM, "EXACT", people(ashaM, 60000, rohitM, 40000, meeraM, 0))))
                    .andExpect(status().isCreated())
                    // Meera was given zero, so she is not part of the split.
                    .andExpect(jsonPath("$.splits.length()").value(2))
                    .andExpect(jsonPath("$.splits[0].shareMinor").value(60000))
                    .andExpect(jsonPath("$.splits[0].splitValue").value(60000));

            as(asha, create(base, body("Percent", 10001, rohitM, "PERCENT", people(ashaM, 5000, rohitM, 3000, meeraM, 2000))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.splits[0].shareMinor").value(5001))
                    .andExpect(jsonPath("$.splits[1].shareMinor").value(3000))
                    .andExpect(jsonPath("$.splits[2].shareMinor").value(2000))
                    .andExpect(jsonPath("$.splits[0].splitValue").value(5000))
                    .andExpect(jsonPath("$.yourNetMinor").value(-5001));

            as(asha, create(base, body("Shares", 10000, meeraM, "SHARES", people(ashaM, 200, rohitM, 100, meeraM, 100))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.paidBy.displayName").value("Meera"))
                    .andExpect(jsonPath("$.splits[0].shareMinor").value(5000))
                    .andExpect(jsonPath("$.splits[1].shareMinor").value(2500))
                    .andExpect(jsonPath("$.splits[1].splitValue").value(100));
        }

        @Test
        void thePayerNeedNotBeInTheSplitAndOnePersonCanTakeItAll() throws Exception {
            as(asha, create(base, body("Gift for Rohit", 250000, ashaM, "EQUAL", people(rohitM, null))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.splits.length()").value(1))
                    .andExpect(jsonPath("$.splits[0].shareMinor").value(250000))
                    .andExpect(jsonPath("$.yourShareMinor").value(0))
                    .andExpect(jsonPath("$.yourNetMinor").value(250000));
        }

        @Test
        void sharesSentByTheClientAreIgnored() throws Exception {
            String forged = json(
                    "{'description':'Forged','amountMinor':10000,'paidByMemberId':%d,'category':'FOOD',"
                            + "'expenseDate':'2026-11-25','splitType':'EQUAL','yourNetMinor':999999,"
                            + "'participants':[{'memberId':%d,'value':null,'shareMinor':1},"
                            + "{'memberId':%d,'value':null,'shareMinor':9999}]}",
                    ashaM, ashaM, rohitM);
            as(asha, create(base, forged))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.splits[0].shareMinor").value(5000))
                    .andExpect(jsonPath("$.splits[1].shareMinor").value(5000))
                    .andExpect(jsonPath("$.yourNetMinor").value(5000));
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            "'description':''                    | description",
            "'amountMinor':0                     | amountMinor",
            "'amountMinor':-500                  | amountMinor",
            "'amountMinor':10000000001           | amountMinor",
            "'category':null                     | category",
            "'expenseDate':'2026-11-27'          | expenseDate",
            "'expenseDate':'1999-12-31'          | expenseDate",
            "'paidByMemberId':999999             | paidByMemberId",
            "'splitType':null                    | splitType",
            "'participants':[]                   | participants",
        })
        void rejectsInvalidFieldsAndNamesThem(String override, String field) throws Exception {
            String key = override.substring(0, override.indexOf(':'));
            String valid = equalAmongAll("Dinner", 10000, ashaM);
            // Replace the one field under test in an otherwise valid body.
            String invalid = valid.replaceFirst(
                    java.util.regex.Pattern.quote(json(key)) + ":(\\[.*\\]|\"[^\"]*\"|[^,}]*)",
                    java.util.regex.Matcher.quoteReplacement(json(override)));
            assertThat(invalid).isNotEqualTo(valid);

            as(asha, create(base, invalid))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[?(@.field=='" + field + "')]").exists());
            assertThat(count("SELECT COUNT(*) FROM expenses")).isZero();
        }

        @Test
        void tomorrowIsAllowedForPeopleAheadOfTheServerClock() throws Exception {
            String tomorrow = equalAmongAll("Dinner", 10000, ashaM).replace("2026-11-25", "2026-11-26");
            as(asha, create(base, tomorrow)).andExpect(status().isCreated());
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
            "EXACT   | 6000 | 3999",
            "EXACT   | 6000 | 4001",
            "PERCENT | 5000 | 4999",
            "PERCENT | 5000 | 5001",
            "SHARES  | 100  | 0",
            "EQUAL   | 5000 | 5000",
        })
        void rejectsSplitsThatDoNotAddUp(String type, String first, String second) throws Exception {
            as(asha, create(base, body("Bad split", 10000, ashaM, type, people(ashaM, first, rohitM, second))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("SPLIT_INVALID"))
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("participants"));
            assertThat(count("SELECT COUNT(*) FROM expenses")).isZero();
        }

        @Test
        void rejectsTheSamePersonTwice() throws Exception {
            as(asha, create(base, body("Twice", 10000, ashaM, "EQUAL", people(ashaM, null, ashaM, null))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("SPLIT_INVALID"));
        }

        @Test
        void someoneWhoHasLeftCannotBePutInANewExpense() throws Exception {
            as(asha, delete("/api/v1/circles/" + circle + "/members/" + rohitM)).andExpect(status().isNoContent());

            as(asha, create(base, body("After he left", 10000, ashaM, "EQUAL", people(ashaM, null, rohitM, null))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("SPLIT_INVALID"));
            as(asha, create(base, body("He paid", 10000, rohitM, "EQUAL", people(ashaM, null))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("paidByMemberId"));
        }
    }

    @Nested
    class Idempotency {

        @Test
        void aRepeatedKeyReturnsTheFirstExpenseInsteadOfMakingAnother() throws Exception {
            String key = UUID.randomUUID().toString();
            String body = equalAmongAll("Dinner", 480000, ashaM);

            long first = idOf(as(asha, postJson(base, body).header("Idempotency-Key", key))
                    .andExpect(status().isCreated())
                    .andReturn());
            long second = idOf(as(asha, postJson(base, body).header("Idempotency-Key", key.toUpperCase()))
                    .andExpect(status().isOk())
                    .andReturn());

            assertThat(second).isEqualTo(first);
            assertThat(count("SELECT COUNT(*) FROM expenses")).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM expense_splits")).isEqualTo(3);
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE type = 'EXPENSE_ADDED'")).isEqualTo(1);
        }

        @Test
        void theKeyIsRequiredAndMustBeAUuid() throws Exception {
            String body = equalAmongAll("Dinner", 480000, ashaM);
            as(asha, postJson(base, body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
            as(asha, postJson(base, body).header("Idempotency-Key", "not-a-uuid"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            assertThat(count("SELECT COUNT(*) FROM expenses")).isZero();
        }

        @Test
        void aDoubleClickSentAtTheSameInstantStillCreatesOneExpense() throws Exception {
            String key = UUID.randomUUID().toString();
            String body = equalAmongAll("Double click", 480000, ashaM);

            List<Integer> statuses = inParallel(8, () -> as(asha, postJson(base, body).header("Idempotency-Key", key))
                    .andReturn().getResponse().getStatus());

            assertThat(statuses).containsOnly(200, 201);
            assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
            assertThat(count("SELECT COUNT(*) FROM expenses")).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM expense_splits")).isEqualTo(3);
        }
    }

    @Nested
    class Editing {

        @Test
        void replacesTheDetailsAndTheSharesAndBumpsTheVersion() throws Exception {
            long id = add(asha, equalAmongAll("Dinner", 480000, ashaM));
            String changed = withVersion(
                    body("Dinner and drinks", 600000, rohitM, "SHARES", people(ashaM, 100, rohitM, 200)), 0);

            as(asha, putJson(base + "/" + id, changed))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.description").value("Dinner and drinks"))
                    .andExpect(jsonPath("$.amountMinor").value(600000))
                    .andExpect(jsonPath("$.paidBy.id").value(rohitM))
                    .andExpect(jsonPath("$.splits.length()").value(2))
                    .andExpect(jsonPath("$.splits[0].shareMinor").value(200000))
                    .andExpect(jsonPath("$.splits[1].shareMinor").value(400000))
                    .andExpect(jsonPath("$.yourNetMinor").value(-200000))
                    .andExpect(jsonPath("$.version").value(1));

            // The old shares are gone, not added to.
            assertThat(count("SELECT COUNT(*) FROM expense_splits WHERE expense_id = ?", id)).isEqualTo(2);
            assertThat(jdbc.queryForObject(
                            "SELECT SUM(share_minor) FROM expense_splits WHERE expense_id = ?", Long.class, id))
                    .isEqualTo(600000L);
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE type = 'EXPENSE_UPDATED'")).isEqualTo(1);
        }

        @Test
        void aStaleVersionIsRefusedAndChangesNothing() throws Exception {
            long id = add(asha, equalAmongAll("Dinner", 480000, ashaM));
            as(asha, putJson(base + "/" + id, withVersion(equalAmongAll("First edit", 500000, ashaM), 0)))
                    .andExpect(status().isOk());

            as(asha, putJson(base + "/" + id, withVersion(equalAmongAll("Second edit", 900000, ashaM), 0)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("CONFLICT_STALE_VERSION"));
            as(asha, get(base + "/" + id))
                    .andExpect(jsonPath("$.description").value("First edit"))
                    .andExpect(jsonPath("$.amountMinor").value(500000));
        }

        @Test
        void theVersionIsRequiredAndAnInvalidEditLeavesTheExpenseUntouched() throws Exception {
            long id = add(asha, equalAmongAll("Dinner", 480000, ashaM));
            as(asha, putJson(base + "/" + id, equalAmongAll("No version", 500000, ashaM)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("version"));
            as(asha, putJson(base + "/" + id, withVersion(
                            body("Bad", 10000, ashaM, "PERCENT", people(ashaM, 5000, rohitM, 4000)), 0)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("SPLIT_INVALID"));

            as(asha, get(base + "/" + id))
                    .andExpect(jsonPath("$.description").value("Dinner"))
                    .andExpect(jsonPath("$.splits.length()").value(3))
                    .andExpect(jsonPath("$.version").value(0));
        }

        @Test
        void twoPeopleSavingAtTheSameInstantCannotBothWin() throws Exception {
            // Rohit is made an admin so both people are allowed to edit the expense.
            as(asha, org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .patch("/api/v1/circles/" + circle + "/members/" + rohitM)
                    .contentType(MediaType.APPLICATION_JSON).content(json("{'role':'ADMIN'}")));
            long id = add(asha, equalAmongAll("Dinner", 480000, ashaM));

            List<Callable<Integer>> edits = List.of(
                    () -> as(asha, putJson(base + "/" + id, withVersion(equalAmongAll("Edit by Asha", 500000, ashaM), 0)))
                            .andReturn().getResponse().getStatus(),
                    () -> as(rohit, putJson(base + "/" + id, withVersion(equalAmongAll("Edit by Rohit", 700000, ashaM), 0)))
                            .andReturn().getResponse().getStatus());
            List<Integer> statuses = inParallel(edits);

            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
            assertThat(count("SELECT version FROM expenses WHERE id = ?", id)).isEqualTo(1);
            // Whichever edit won, the stored shares belong to it and add up to its amount.
            Long amount = jdbc.queryForObject("SELECT amount_minor FROM expenses WHERE id = ?", Long.class, id);
            assertThat(jdbc.queryForObject(
                            "SELECT SUM(share_minor) FROM expense_splits WHERE expense_id = ?", Long.class, id))
                    .isEqualTo(amount);
        }
    }

    @Nested
    class DeletingAndRestoring {

        @Test
        void aDeletedExpenseLeavesTheListAndBalancesAndCanBeRestored() throws Exception {
            long id = add(asha, equalAmongAll("Dinner", 480000, ashaM));
            as(asha, get("/api/v1/circles")).andExpect(jsonPath("$.items[0].yourNetMinor").value(320000));

            as(asha, delete(base + "/" + id)).andExpect(status().isNoContent());

            as(asha, get(base)).andExpect(jsonPath("$.items.length()").value(0));
            as(asha, get(base).param("includeDeleted", "true"))
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].deletedAt").isNotEmpty());
            as(asha, get("/api/v1/circles")).andExpect(jsonPath("$.items[0].yourNetMinor").value(0));
            // A deleted expense cannot be edited or deleted again.
            as(asha, putJson(base + "/" + id, withVersion(equalAmongAll("Edit", 1000, ashaM), 0)))
                    .andExpect(status().isNotFound());
            as(asha, delete(base + "/" + id)).andExpect(status().isNotFound());

            as(asha, post(base + "/" + id + "/restore"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deletedAt").value((Object) null))
                    .andExpect(jsonPath("$.splits.length()").value(3));
            as(asha, get("/api/v1/circles")).andExpect(jsonPath("$.items[0].yourNetMinor").value(320000));
            as(asha, post(base + "/" + id + "/restore")).andExpect(status().isNotFound());
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE type IN ('EXPENSE_DELETED','EXPENSE_RESTORED')"))
                    .isEqualTo(2);
        }

        @Test
        void anExpenseCannotBeRestoredOnceSomeoneInItHasLeft() throws Exception {
            // Rohit lent money to nobody and owes nothing here, so he is free to leave afterwards.
            long id = add(asha, body("Asha and Meera", 10000, ashaM, "EQUAL", people(ashaM, null, meeraM, null)));
            as(asha, delete(base + "/" + id)).andExpect(status().isNoContent());
            as(asha, delete("/api/v1/circles/" + circle + "/members/" + meeraM)).andExpect(status().isNoContent());

            as(asha, post(base + "/" + id + "/restore"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("SPLIT_INVALID"));
        }
    }

    @Nested
    class Permissions {

        @Test
        void onlyTheCreatorOrAnAdminCanEditDeleteOrRestore() throws Exception {
            Signed kabir = register("Kabir", "kabir@example.com");
            join(asha, circle, kabir, "Kabir");
            // Rohit, a plain member, adds an expense.
            long id = add(rohit, equalAmongAll("Expense by Rohit", 30000, rohitM));
            String edit = withVersion(equalAmongAll("Changed", 30000, rohitM), 0);

            // Kabir, another plain member, can see it but not change it.
            as(kabir, get(base + "/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.canEdit").value(false));
            as(kabir, putJson(base + "/" + id, edit)).andExpect(status().isForbidden());
            as(kabir, delete(base + "/" + id)).andExpect(status().isForbidden());

            // Rohit (creator) can edit; Asha (admin) can delete and restore.
            as(rohit, putJson(base + "/" + id, edit)).andExpect(status().isOk());
            as(asha, delete(base + "/" + id)).andExpect(status().isNoContent());
            as(kabir, post(base + "/" + id + "/restore")).andExpect(status().isForbidden());
            as(asha, post(base + "/" + id + "/restore")).andExpect(status().isOk());
        }

        @Test
        void peopleOutsideTheCircleGet404ForEveryExpenseRequestAndAnonymousCallersGet401() throws Exception {
            long id = add(asha, equalAmongAll("Dinner", 480000, ashaM));
            Signed outsider = register("Outsider", "outsider@example.com");
            String valid = equalAmongAll("Intruder", 100, ashaM);

            MockHttpServletRequestBuilder[] everything = {
                get(base),
                create(base, valid),
                get(base + "/" + id),
                putJson(base + "/" + id, withVersion(valid, 0)),
                delete(base + "/" + id),
                post(base + "/" + id + "/restore"),
            };
            for (MockHttpServletRequestBuilder request : everything) {
                as(outsider, request).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
            }
            mvc.perform(get(base)).andExpect(status().isUnauthorized());
            mvc.perform(create(base, valid)).andExpect(status().isUnauthorized());

            as(asha, get(base + "/" + id)).andExpect(jsonPath("$.description").value("Dinner"));
            assertThat(count("SELECT COUNT(*) FROM expenses")).isEqualTo(1);
        }

        @Test
        void anExpenseIdFromAnotherCircleCannotBeReachedThroughYourOwn() throws Exception {
            long theirCircle = createCircle(rohit, "Rohit alone");
            long rohitInOwn = jdbc.queryForObject(
                    "SELECT id FROM circle_members WHERE circle_id = ?", Long.class, theirCircle);
            long theirs = idOf(as(rohit, create(
                            "/api/v1/circles/" + theirCircle + "/expenses",
                            body("Private", 5000, rohitInOwn, "EQUAL", people(rohitInOwn, null))))
                    .andReturn());

            as(asha, get(base + "/" + theirs)).andExpect(status().isNotFound());
            as(asha, delete(base + "/" + theirs)).andExpect(status().isNotFound());
            as(asha, putJson(base + "/" + theirs, withVersion(equalAmongAll("Hijack", 1, ashaM), 0)))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    class CrossCircleIntegrity {

        private long otherMember;

        @BeforeEach
        void anotherCircle() throws Exception {
            Signed stranger = register("Stranger", "stranger@example.com");
            long other = createCircle(stranger, "Elsewhere");
            otherMember = jdbc.queryForObject("SELECT id FROM circle_members WHERE circle_id = ?", Long.class, other);
        }

        @Test
        void aMemberOfAnotherCircleIsRefusedAsPayerOrParticipantAndNothingIsWritten() throws Exception {
            as(asha, create(base, body("Foreign payer", 10000, otherMember, "EQUAL", people(ashaM, null))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("paidByMemberId"));
            as(asha, create(base, body("Foreign participant", 10000, ashaM, "EQUAL", people(ashaM, null, otherMember, null))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("SPLIT_INVALID"));

            long id = add(asha, equalAmongAll("Real", 10000, ashaM));
            as(asha, putJson(base + "/" + id, withVersion(
                            body("Edited in", 10000, ashaM, "EQUAL", people(ashaM, null, otherMember, null)), 0)))
                    .andExpect(status().isBadRequest());

            assertThat(count("SELECT COUNT(*) FROM expenses")).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM expense_splits WHERE member_id = ?", otherMember)).isZero();
            as(asha, get(base + "/" + id)).andExpect(jsonPath("$.description").value("Real"));
        }

        @Test
        void theDatabaseItselfRefusesRowsThatMixCircles() throws Exception {
            long id = add(asha, equalAmongAll("Real", 10000, ashaM));
            long otherCircle = jdbc.queryForObject(
                    "SELECT circle_id FROM circle_members WHERE id = ?", Long.class, otherMember);

            // An expense in our circle paid by a member of another circle.
            assertThatThrownBy(() -> jdbc.update(
                            "INSERT INTO expenses (circle_id, description, amount_minor, paid_by_member_id, category,"
                                    + " expense_date, split_type, created_by_member_id, created_at, updated_at)"
                                    + " VALUES (?, 'x', 100, ?, 'FOOD', '2026-11-25', 'EQUAL', ?, NOW(6), NOW(6))",
                            circle, otherMember, ashaM))
                    .isInstanceOf(DataIntegrityViolationException.class);
            // A share for a member of another circle.
            assertThatThrownBy(() -> jdbc.update(
                            "INSERT INTO expense_splits (expense_id, circle_id, member_id, share_minor) VALUES (?, ?, ?, 1)",
                            id, circle, otherMember))
                    .isInstanceOf(DataIntegrityViolationException.class);
            // A share that claims a different circle from its expense.
            assertThatThrownBy(() -> jdbc.update(
                            "INSERT INTO expense_splits (expense_id, circle_id, member_id, share_minor) VALUES (?, ?, ?, 1)",
                            id, otherCircle, otherMember))
                    .isInstanceOf(DataIntegrityViolationException.class);
            // And the amount rules hold at the database too.
            assertThatThrownBy(() -> jdbc.update("UPDATE expenses SET amount_minor = 0 WHERE id = ?", id))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class)
                    .hasMessageContaining("ck_expenses_amount");
        }
    }

    @Nested
    class ListingAndBalances {

        @Test
        void listsNewestFirstInPages() throws Exception {
            for (int day = 1; day <= 5; day++) {
                add(asha, equalAmongAll("Day " + day, 1000L * day, ashaM).replace("2026-11-25", "2026-11-0" + day));
            }
            as(asha, get(base).param("size", "2"))
                    .andExpect(jsonPath("$.items.length()").value(2))
                    .andExpect(jsonPath("$.items[0].description").value("Day 5"))
                    .andExpect(jsonPath("$.items[1].description").value("Day 4"))
                    .andExpect(jsonPath("$.page").value(0))
                    .andExpect(jsonPath("$.size").value(2))
                    .andExpect(jsonPath("$.totalItems").value(5))
                    .andExpect(jsonPath("$.totalPages").value(3));
            as(asha, get(base).param("size", "2").param("page", "2"))
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].description").value("Day 1"));
            // Absurd sizes are clamped rather than obeyed.
            as(asha, get(base).param("size", "100000")).andExpect(jsonPath("$.size").value(100));
        }

        @Test
        void everyonesNetBalanceFollowsTheExpensesAndAlwaysSumsToZero() throws Exception {
            add(asha, equalAmongAll("Stay", 1840000, ashaM));
            add(rohit, body("Dinner", 480000, rohitM, "PERCENT", people(ashaM, 5000, rohitM, 2500, meeraM, 2500)));
            add(asha, body("Cab", 10001, meeraM, "SHARES", people(ashaM, 100, rohitM, 100, meeraM, 100)));

            as(asha, get("/api/v1/circles/" + circle)).andExpect(jsonPath("$.yourNetMinor").value(1840000 - 613334 - 240000 - 3334));
            as(rohit, get("/api/v1/circles/" + circle)).andExpect(jsonPath("$.yourNetMinor").value(480000 - 613333 - 120000 - 3334));

            Long total = jdbc.queryForObject(
                    "SELECT (SELECT SUM(amount_minor) FROM expenses WHERE deleted_at IS NULL)"
                            + " - (SELECT SUM(share_minor) FROM expense_splits)",
                    Long.class);
            assertThat(total).isZero();
        }

        @Test
        void someoneWhoOwesOrIsOwedCannotLeaveOrBeRemoved() throws Exception {
            add(asha, equalAmongAll("Dinner", 480000, ashaM));

            as(rohit, delete("/api/v1/circles/" + circle + "/members/" + rohitM))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("BALANCE_NOT_ZERO"));
            as(asha, delete("/api/v1/circles/" + circle + "/members/" + meeraM))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("BALANCE_NOT_ZERO"));
        }

        @Test
        void aSettledPlaceholderWhoAppearsInTheLedgerIsMarkedRemovedNotDeleted() throws Exception {
            // Meera paid for herself only: she is in the ledger but owes and is owed nothing.
            long id = add(asha, body("Meera alone", 5000, meeraM, "EQUAL", people(meeraM, null)));

            as(asha, delete("/api/v1/circles/" + circle + "/members/" + meeraM)).andExpect(status().isNoContent());

            assertThat(jdbc.queryForObject("SELECT status FROM circle_members WHERE id = ?", String.class, meeraM))
                    .isEqualTo("REMOVED");
            // Her name still shows on the expense she was part of.
            as(asha, get(base + "/" + id)).andExpect(jsonPath("$.paidBy.displayName").value("Meera"));
        }
    }
}
