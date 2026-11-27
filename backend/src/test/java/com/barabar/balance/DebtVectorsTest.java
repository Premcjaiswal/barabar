package com.barabar.balance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.balance.Debts.Payment;
import com.barabar.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The shared balance vectors, put through the real API against MySQL: the same ledgers the
 * landing page's example is checked with (frontend/src/lib/debts.test.ts). If both pass,
 * the example on the landing page shows what the application itself would show.
 */
class DebtVectorsTest extends IntegrationTest {

    /** The vectors, as parsed JSON. Also used by {@link DebtsTest}, which needs no database. */
    static List<Map<String, Object>> ledgers() {
        try (InputStream in = DebtVectorsTest.class.getResourceAsStream("/vectors/debt-vectors.json")) {
            return JsonPath.read(new String(in.readAllBytes(), StandardCharsets.UTF_8), "$.ledgers");
        } catch (Exception e) {
            throw new IllegalStateException("Could not read debt-vectors.json", e);
        }
    }

    static long asLong(Object number) {
        return ((Number) number).longValue();
    }

    static Map<Long, Long> expectedNet(Map<String, Object> ledger) {
        Map<Long, Long> net = new TreeMap<>();
        List<Map<String, Object>> rows = JsonPath.read(ledger, "$.expectedNet");
        rows.forEach(row -> net.put(asLong(row.get("memberId")), asLong(row.get("netMinor"))));
        return net;
    }

    static List<Payment> expectedPayments(Map<String, Object> ledger) {
        List<Map<String, Object>> rows = JsonPath.read(ledger, "$.expectedPayments");
        return rows.stream()
                .map(row -> new Payment(
                        asLong(row.get("fromMemberId")), asLong(row.get("toMemberId")), asLong(row.get("amountMinor"))))
                .toList();
    }

    @Test
    void everyLedgerGivesTheExpectedBalancesAndPaymentsThroughTheApi() throws Exception {
        Signed asha = register("Asha Rao", "asha@example.com");
        List<Map<String, Object>> ledgers = ledgers();
        assertThat(ledgers).hasSizeGreaterThanOrEqualTo(20);

        for (Map<String, Object> ledger : ledgers) {
            String name = (String) ledger.get("name");
            long circle = createCircle(asha, "Vector");
            // Vector member n is the nth person to join, so ids keep the vector's order.
            Map<Long, Long> realId = new HashMap<>();
            realId.put(1L, jdbc.queryForObject("SELECT id FROM circle_members WHERE circle_id = ?", Long.class, circle));
            for (long n = 2; n <= asLong(ledger.get("members")); n++) {
                realId.put(n, addPerson(asha, circle, "Member " + n));
            }
            Map<Long, Long> vectorId = new HashMap<>();
            realId.forEach((vector, real) -> vectorId.put(real, vector));

            List<Map<String, Object>> expenses = JsonPath.read(ledger, "$.expenses");
            for (Map<String, Object> expense : expenses) {
                List<Map<String, Object>> participants = JsonPath.read(expense, "$.participants");
                List<String> people = new ArrayList<>();
                for (Map<String, Object> p : participants) {
                    people.add("{\"memberId\":" + realId.get(asLong(p.get("memberId"))) + ",\"value\":" + p.get("value") + "}");
                }
                String body = "{\"description\":\"" + expense.get("description") + "\",\"amountMinor\":"
                        + expense.get("amountMinor") + ",\"paidByMemberId\":"
                        + realId.get(asLong(expense.get("paidByMemberId")))
                        + ",\"category\":\"OTHER\",\"expenseDate\":\"2026-11-25\",\"splitType\":\""
                        + expense.get("splitType") + "\",\"participants\":[" + String.join(",", people) + "]}";
                as(asha, postJson("/api/v1/circles/" + circle + "/expenses", body)
                                .header("Idempotency-Key", UUID.randomUUID().toString()))
                        .andExpect(status().isCreated());
            }
            List<Map<String, Object>> settlements = JsonPath.read(ledger, "$.settlements");
            for (Map<String, Object> s : settlements) {
                as(asha, postJson("/api/v1/circles/" + circle + "/settlements", json(
                                        "{'fromMemberId':%d,'toMemberId':%d,'amountMinor':%d,'settledOn':'2026-11-25'}",
                                        realId.get(asLong(s.get("fromMemberId"))), realId.get(asLong(s.get("toMemberId"))),
                                        asLong(s.get("amountMinor"))))
                                .header("Idempotency-Key", UUID.randomUUID().toString()))
                        .andExpect(status().isCreated());
            }

            String balances = as(asha, get("/api/v1/circles/" + circle + "/balances?mode=SIMPLIFIED"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

            Map<Long, Long> net = new TreeMap<>();
            List<Map<String, Object>> members = JsonPath.read(balances, "$.members");
            for (Map<String, Object> m : members) {
                if (asLong(m.get("netMinor")) != 0) {
                    net.put(vectorId.get(asLong(m.get("memberId"))), asLong(m.get("netMinor")));
                }
            }
            assertThat(net).as("net balances of '%s'", name).isEqualTo(expectedNet(ledger));

            List<Payment> payments = new ArrayList<>();
            List<Map<String, Object>> debts = JsonPath.read(balances, "$.debts");
            for (Map<String, Object> d : debts) {
                payments.add(new Payment(
                        vectorId.get(asLong(JsonPath.read(d, "$.from.id"))),
                        vectorId.get(asLong(JsonPath.read(d, "$.to.id"))),
                        asLong(d.get("amountMinor"))));
            }
            // The API lists the caller's own payments first; the set of payments is what must agree.
            assertThat(payments).as("payments of '%s'", name).containsExactlyInAnyOrderElementsOf(expectedPayments(ledger));
        }
    }
}
