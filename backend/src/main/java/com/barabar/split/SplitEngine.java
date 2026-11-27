package com.barabar.split;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Works out each person's share of an expense. Pure: no Spring, no database, no clock.
 * Every amount is a whole number of paise and no floating-point arithmetic is used, so the
 * shares always add up to the amount exactly (docs/ARCHITECTURE.md sections 5.1 to 5.3).
 *
 * The frontend has a TypeScript mirror of this class (frontend/src/lib/split.ts). Both run
 * the same vectors in backend/src/test/resources/vectors/split-vectors.json.
 */
public final class SplitEngine {

    public enum SplitType {
        EQUAL,
        EXACT,
        PERCENT,
        SHARES
    }

    /**
     * One person in the split and what was entered for them: nothing for EQUAL, paise for
     * EXACT, basis points for PERCENT (10000 = 100%), hundredths of a share for SHARES.
     */
    public record Participant(long memberId, Long value) {
    }

    /** A person's computed share, with the value that was entered so the form can be shown again. */
    public record Share(long memberId, long shareMinor, Long splitValue) {
    }

    /** The inputs do not describe a valid split. The message is written for the person entering it. */
    public static final class SplitException extends RuntimeException {
        public SplitException(String message) {
            super(message);
        }
    }

    /** ₹10 crore. */
    public static final long MAX_AMOUNT_MINOR = 10_000_000_000L;
    public static final int MAX_PARTICIPANTS = 50;
    public static final long FULL_PERCENT = 10_000L;
    /** 10,000 shares, in hundredths. */
    public static final long MAX_SHARE_WEIGHT = 1_000_000L;

    private SplitEngine() {
    }

    /**
     * @return the non-zero shares, in the order the participants were given. They always sum to {@code amountMinor}.
     * @throws SplitException when the inputs break a rule
     */
    public static List<Share> split(long amountMinor, SplitType type, List<Participant> participants) {
        if (amountMinor < 1 || amountMinor > MAX_AMOUNT_MINOR) {
            throw new SplitException("The amount must be between ₹0.01 and ₹10,00,00,000.00.");
        }
        if (participants == null || participants.isEmpty()) {
            throw new SplitException("Choose at least one person to split with.");
        }
        if (participants.size() > MAX_PARTICIPANTS) {
            throw new SplitException("An expense can be split among at most " + MAX_PARTICIPANTS + " people.");
        }
        Set<Long> seen = new HashSet<>();
        for (Participant p : participants) {
            if (!seen.add(p.memberId())) {
                throw new SplitException("Each person can appear only once in a split.");
            }
        }

        long[] shares = switch (type) {
            case EQUAL -> equal(amountMinor, participants);
            case EXACT -> exact(amountMinor, participants);
            case PERCENT -> percent(amountMinor, participants);
            case SHARES -> byShares(amountMinor, participants);
        };

        List<Share> result = new ArrayList<>(participants.size());
        for (int i = 0; i < shares.length; i++) {
            if (shares[i] > 0) {
                Participant p = participants.get(i);
                result.add(new Share(p.memberId(), shares[i], p.value()));
            }
        }
        return result;
    }

    private static long[] equal(long amount, List<Participant> participants) {
        long[] weights = new long[participants.size()];
        for (int i = 0; i < weights.length; i++) {
            if (participants.get(i).value() != null) {
                throw new SplitException("An equal split takes no amounts per person.");
            }
            weights[i] = 1;
        }
        return allocate(amount, weights, participants);
    }

    private static long[] exact(long amount, List<Participant> participants) {
        long[] shares = new long[participants.size()];
        long total = 0;
        for (int i = 0; i < shares.length; i++) {
            long value = required(participants.get(i), "Enter an amount for each person.");
            if (value < 0 || value > amount) {
                throw new SplitException("Each person's amount must be between zero and the total.");
            }
            shares[i] = value;
            total += value;
        }
        if (total != amount) {
            throw new SplitException("The amounts must add up to the total.");
        }
        return shares;
    }

    private static long[] percent(long amount, List<Participant> participants) {
        long[] weights = new long[participants.size()];
        long total = 0;
        for (int i = 0; i < weights.length; i++) {
            long value = required(participants.get(i), "Enter a percentage for each person.");
            if (value < 0 || value > FULL_PERCENT) {
                throw new SplitException("Each percentage must be between 0 and 100.");
            }
            weights[i] = value;
            total += value;
        }
        if (total != FULL_PERCENT) {
            throw new SplitException("The percentages must add up to 100.");
        }
        return allocate(amount, weights, participants);
    }

    private static long[] byShares(long amount, List<Participant> participants) {
        long[] weights = new long[participants.size()];
        for (int i = 0; i < weights.length; i++) {
            long value = required(participants.get(i), "Enter the number of shares for each person.");
            if (value < 1 || value > MAX_SHARE_WEIGHT) {
                throw new SplitException("Each person needs between 0.01 and 10,000 shares.");
            }
            weights[i] = value;
        }
        return allocate(amount, weights, participants);
    }

    private static long required(Participant participant, String message) {
        if (participant.value() == null) {
            throw new SplitException(message);
        }
        return participant.value();
    }

    /**
     * Largest-remainder allocation. Each person first gets their exact share rounded down;
     * the few paise left over go one each to those with the largest fractional part, and
     * ties go to the lower member id. The result does not depend on input order.
     */
    private static long[] allocate(long amount, long[] weights, List<Participant> participants) {
        int n = weights.length;
        long totalWeight = 0;
        for (long weight : weights) {
            totalWeight = Math.addExact(totalWeight, weight);
        }

        long[] shares = new long[n];
        long[] fractions = new long[n];
        long assigned = 0;
        for (int i = 0; i < n; i++) {
            // At the documented limits this product is at most 1e16, far inside a long;
            // multiplyExact turns any future breach of those limits into an error, not a wrong answer.
            long product = Math.multiplyExact(amount, weights[i]);
            shares[i] = product / totalWeight;
            fractions[i] = product % totalWeight;
            assigned += shares[i];
        }

        long leftover = amount - assigned;
        List<Integer> order = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            order.add(i);
        }
        order.sort(Comparator.<Integer>comparingLong(i -> fractions[i]).reversed()
                .thenComparingLong(i -> participants.get(i).memberId()));
        for (int k = 0; k < leftover; k++) {
            shares[order.get(k)] += 1;
        }
        return shares;
    }
}
