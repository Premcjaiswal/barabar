package com.barabar.balance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.barabar.balance.Debts.Owed;
import com.barabar.balance.Debts.Payment;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** The "who pays whom" arithmetic, with no database. */
class DebtsTest {

    private static final long A = 1;
    private static final long B = 2;
    private static final long C = 3;
    private static final long D = 4;

    private static Map<Long, Long> withoutZeros(Map<Long, Long> net) {
        Map<Long, Long> copy = new HashMap<>(net);
        copy.values().removeIf(v -> v == 0);
        return copy;
    }

    /** The same vectors the landing page's TypeScript port is tested with. */
    @TestFactory
    Stream<DynamicTest> sharedVectors() {
        return DebtVectorsTest.ledgers().stream().map(ledger -> DynamicTest.dynamicTest((String) ledger.get("name"), () -> {
            Map<Long, Long> net = DebtVectorsTest.expectedNet(ledger);
            List<Payment> payments = Debts.simplify(net);
            assertThat(payments).containsExactlyElementsOf(DebtVectorsTest.expectedPayments(ledger));
            assertThat(Debts.netOf(payments)).isEqualTo(net);
        }));
    }

    @Nested
    class Simplify {

        @Test
        void theWorkedExampleFromTheArchitectureDocument() {
            assertThat(Debts.simplify(Map.of(A, 5000L, B, 1000L, C, -3500L, D, -2500L)))
                    .containsExactly(new Payment(C, A, 3500), new Payment(D, A, 1500), new Payment(D, B, 1000));
        }

        @Test
        void twoPeopleNeedOnePayment() {
            assertThat(Debts.simplify(Map.of(A, 671500L, B, -671500L))).containsExactly(new Payment(B, A, 671500));
        }

        @Test
        void aChainCollapsesSoTheMiddlePersonPaysNobody() {
            // C owes B 100 and B owes A 100: B is at zero and drops out.
            assertThat(Debts.simplify(Map.of(A, 100L, B, 0L, C, -100L))).containsExactly(new Payment(C, A, 100));
        }

        @Test
        void equalAmountsAreMatchedLowerIdFirstSoTheAnswerNeverVaries() {
            List<Payment> expected =
                    List.of(new Payment(C, A, 200), new Payment(D, B, 200));
            assertThat(Debts.simplify(Map.of(A, 200L, B, 200L, C, -200L, D, -200L))).isEqualTo(expected);
            // The same balances supplied in another order give the same payments.
            Map<Long, Long> reordered = new java.util.LinkedHashMap<>();
            reordered.put(D, -200L);
            reordered.put(B, 200L);
            reordered.put(C, -200L);
            reordered.put(A, 200L);
            assertThat(Debts.simplify(reordered)).isEqualTo(expected);
        }

        @Test
        void aSinglePaisaIsNotLost() {
            assertThat(Debts.simplify(Map.of(A, 1L, B, 3333L, C, -3334L)))
                    .containsExactly(new Payment(C, B, 3333), new Payment(C, A, 1));
        }

        @Test
        void nobodyOwesAnythingWhenEveryoneIsAtZeroOrThereIsNoOne() {
            assertThat(Debts.simplify(Map.of())).isEmpty();
            assertThat(Debts.simplify(Map.of(A, 0L, B, 0L))).isEmpty();
        }

        @Test
        void balancesThatDoNotAddUpToZeroAreRefusedRatherThanGuessedAt() {
            assertThatThrownBy(() -> Debts.simplify(Map.of(A, 100L, B, -99L)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("add up to 1");
        }

        @Test
        void randomBalancesAreAlwaysSettledExactlyInFewerPaymentsThanPeople() {
            Random random = new Random(20261126);
            for (int round = 0; round < 3000; round++) {
                int people = 2 + random.nextInt(14);
                Map<Long, Long> net = new HashMap<>();
                long sum = 0;
                for (long id = 1; id < people; id++) {
                    // A fifth of people are exactly settled, and the amounts span paise to crores.
                    long amount = random.nextInt(5) == 0 ? 0 : random.nextLong(-5_000_000_000L, 5_000_000_001L);
                    net.put(id, amount);
                    sum += amount;
                }
                net.put((long) people, -sum);

                List<Payment> payments = Debts.simplify(net);

                long unsettled = net.values().stream().filter(v -> v != 0).count();
                assertThat(payments.size()).isLessThanOrEqualTo((int) Math.max(unsettled - 1, 0));
                assertThat(payments).allSatisfy(p -> {
                    assertThat(p.amountMinor()).isPositive();
                    // Money only ever flows from someone who owes to someone who is owed.
                    assertThat(net.get(p.fromMemberId())).isNegative();
                    assertThat(net.get(p.toMemberId())).isPositive();
                });
                // Making every payment leaves each person at exactly zero.
                assertThat(Debts.netOf(payments)).isEqualTo(withoutZeros(net));
            }
        }
    }

    @Nested
    class Pairwise {

        @Test
        void theTwoDirectionsBetweenAPairAreSetAgainstEachOther() {
            assertThat(Debts.pairwise(List.of(new Owed(A, B, 500), new Owed(B, A, 200))))
                    .containsExactly(new Payment(A, B, 300));
            assertThat(Debts.pairwise(List.of(new Owed(A, B, 200), new Owed(B, A, 500))))
                    .containsExactly(new Payment(B, A, 300));
        }

        @Test
        void equalAndOppositeDebtsCancelCompletely() {
            assertThat(Debts.pairwise(List.of(new Owed(A, B, 250), new Owed(B, A, 250)))).isEmpty();
            assertThat(Debts.pairwise(List.of())).isEmpty();
        }

        @Test
        void nothingIsReroutedThroughAThirdPerson() {
            // C owes B and B owes A the same amount. Simplified, C would pay A; pairwise keeps both debts.
            assertThat(Debts.pairwise(List.of(new Owed(C, B, 100), new Owed(B, A, 100))))
                    .containsExactly(new Payment(B, A, 100), new Payment(C, B, 100));
        }

        @Test
        void severalEntriesForOnePairAreAddedUpAndTheListIsLargestFirst() {
            assertThat(Debts.pairwise(List.of(
                            new Owed(A, B, 100), new Owed(A, B, 50), new Owed(C, D, 900), new Owed(D, A, 150))))
                    .containsExactly(new Payment(C, D, 900), new Payment(A, B, 150), new Payment(D, A, 150));
        }

        @Test
        void aPersonCannotOweThemself() {
            assertThat(Debts.pairwise(List.of(new Owed(A, A, 500)))).isEmpty();
        }
    }

    /**
     * Builds random ledgers the way the application does (expenses with shares, and
     * settlements), then checks that both ways of presenting the debts describe exactly the
     * same net balances as the ledger itself.
     */
    @Test
    void bothModesAlwaysDescribeTheSameNetBalancesAsTheLedger() {
        Random random = new Random(5);
        for (int round = 0; round < 1500; round++) {
            int people = 2 + random.nextInt(8);
            Map<Long, Long> net = new HashMap<>();
            List<Owed> direct = new ArrayList<>();

            int expenses = random.nextInt(12);
            for (int e = 0; e < expenses; e++) {
                long payer = 1 + random.nextInt(people);
                long remaining = 1 + random.nextLong(2_000_000);
                net.merge(payer, remaining, Long::sum);
                // Hand the amount out to random people in random pieces; the last piece takes the rest.
                while (remaining > 0) {
                    long member = 1 + random.nextInt(people);
                    long share = random.nextInt(4) == 0 ? remaining : 1 + random.nextLong(remaining);
                    remaining -= share;
                    net.merge(member, -share, Long::sum);
                    direct.add(new Owed(member, payer, share));
                }
            }
            int settlements = random.nextInt(6);
            for (int s = 0; s < settlements; s++) {
                long from = 1 + random.nextInt(people);
                long to = 1 + random.nextInt(people);
                if (from == to) {
                    continue;
                }
                long amount = 1 + random.nextLong(1_000_000);
                net.merge(from, amount, Long::sum);
                net.merge(to, -amount, Long::sum);
                // Paying someone is the same as them owing you that much.
                direct.add(new Owed(to, from, amount));
            }

            assertThat(net.values().stream().mapToLong(Long::longValue).sum()).isZero();
            Map<Long, Long> expected = withoutZeros(net);
            assertThat(Debts.netOf(Debts.pairwise(direct))).isEqualTo(expected);
            assertThat(Debts.netOf(Debts.simplify(net))).isEqualTo(expected);
        }
    }
}
