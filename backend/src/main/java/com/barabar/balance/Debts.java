package com.barabar.balance;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Turns balances into "who pays whom". Pure functions with no database or framework, so
 * the arithmetic can be tested exhaustively (docs/ARCHITECTURE.md sections 5.5 and 5.6).
 * All amounts are integer paise.
 */
public final class Debts {

    private Debts() {
    }

    /** One payment that would reduce what is owed: {@code from} pays {@code to}. */
    public record Payment(long fromMemberId, long toMemberId, long amountMinor) {
    }

    /** A total one member owes another directly, before the opposite direction is taken off. */
    public record Owed(long debtorId, long creditorId, long amountMinor) {
    }

    private record Open(long memberId, long amountMinor) {
    }

    /** Largest amount first; the lower member id first among equals, so the result never varies. */
    private static final Comparator<Open> LARGEST_FIRST =
            Comparator.comparingLong(Open::amountMinor).reversed().thenComparingLong(Open::memberId);

    /**
     * The simplified payments: repeatedly match the person owed the most with the person who
     * owes the most. Each payment brings at least one person to zero, so there are at most
     * n - 1 payments for n people, and making all of them brings everyone to exactly zero.
     *
     * This is a greedy method. It does not always find the fewest possible payments (that
     * problem is NP-hard), but it is deterministic, fast and never needs more than n - 1.
     *
     * @param net each member's net balance; positive is owed money, negative owes. Must sum to zero.
     */
    public static List<Payment> simplify(Map<Long, Long> net) {
        long sum = 0;
        PriorityQueue<Open> creditors = new PriorityQueue<>(LARGEST_FIRST);
        PriorityQueue<Open> debtors = new PriorityQueue<>(LARGEST_FIRST);
        for (Map.Entry<Long, Long> entry : net.entrySet()) {
            long amount = entry.getValue();
            sum = Math.addExact(sum, amount);
            if (amount > 0) {
                creditors.add(new Open(entry.getKey(), amount));
            } else if (amount < 0) {
                debtors.add(new Open(entry.getKey(), -amount));
            }
        }
        if (sum != 0) {
            throw new IllegalArgumentException("Net balances must add up to zero, but add up to " + sum);
        }

        List<Payment> payments = new ArrayList<>();
        while (!creditors.isEmpty() && !debtors.isEmpty()) {
            Open creditor = creditors.poll();
            Open debtor = debtors.poll();
            long pay = Math.min(creditor.amountMinor(), debtor.amountMinor());
            payments.add(new Payment(debtor.memberId(), creditor.memberId(), pay));
            if (creditor.amountMinor() > pay) {
                creditors.add(new Open(creditor.memberId(), creditor.amountMinor() - pay));
            }
            if (debtor.amountMinor() > pay) {
                debtors.add(new Open(debtor.memberId(), debtor.amountMinor() - pay));
            }
        }
        return payments;
    }

    /**
     * The pairwise debts: for each pair of people, what one owes the other directly once
     * the two directions are set against each other. Nothing is rerouted through anyone else.
     * Sorted largest first, then by member ids.
     *
     * @param owed direct totals in any order; the same pair may appear several times and in both directions
     */
    public static List<Payment> pairwise(Collection<Owed> owed) {
        // Keyed by the pair with the lower id first; the value is what the lower id owes the higher.
        Map<List<Long>, Long> lowOwesHigh = new HashMap<>();
        for (Owed o : owed) {
            if (o.debtorId() == o.creditorId()) {
                continue;
            }
            boolean debtorIsLow = o.debtorId() < o.creditorId();
            List<Long> pair = debtorIsLow ? List.of(o.debtorId(), o.creditorId()) : List.of(o.creditorId(), o.debtorId());
            lowOwesHigh.merge(pair, debtorIsLow ? o.amountMinor() : -o.amountMinor(), Math::addExact);
        }

        List<Payment> payments = new ArrayList<>();
        lowOwesHigh.forEach((pair, amount) -> {
            if (amount > 0) {
                payments.add(new Payment(pair.get(0), pair.get(1), amount));
            } else if (amount < 0) {
                payments.add(new Payment(pair.get(1), pair.get(0), -amount));
            }
        });
        payments.sort(Comparator.comparingLong(Payment::amountMinor).reversed()
                .thenComparingLong(Payment::fromMemberId)
                .thenComparingLong(Payment::toMemberId));
        return payments;
    }

    /**
     * The net balances a list of payments stands for: someone due to receive is owed that
     * much, someone due to pay owes it. Both lists above must give back the ledger's own
     * net balances through this, which is how the tests check them.
     */
    public static Map<Long, Long> netOf(Collection<Payment> payments) {
        Map<Long, Long> net = new HashMap<>();
        for (Payment p : payments) {
            net.merge(p.toMemberId(), p.amountMinor(), Math::addExact);
            net.merge(p.fromMemberId(), -p.amountMinor(), Math::addExact);
        }
        net.values().removeIf(v -> v == 0);
        return net;
    }
}
