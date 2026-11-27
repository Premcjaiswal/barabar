package com.barabar.split;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.barabar.split.SplitEngine.Participant;
import com.barabar.split.SplitEngine.Share;
import com.barabar.split.SplitEngine.SplitException;
import com.barabar.split.SplitEngine.SplitType;
import com.jayway.jsonpath.JsonPath;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** The split engine against the shared vectors, plus randomised checks of its invariants. */
class SplitEngineTest {

    private static final String VECTORS = load();

    private static String load() {
        try (InputStream in = SplitEngineTest.class.getResourceAsStream("/vectors/split-vectors.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Could not read split-vectors.json", e);
        }
    }

    private static long asLong(Object number) {
        return ((Number) number).longValue();
    }

    private static List<Participant> participants(Map<String, Object> vector) {
        List<Map<String, Object>> raw = JsonPath.read(vector, "$.participants");
        return raw.stream()
                .map(p -> new Participant(asLong(p.get("memberId")), p.get("value") == null ? null : asLong(p.get("value"))))
                .toList();
    }

    private static Map<Long, Long> byMember(List<Share> shares) {
        Map<Long, Long> map = new TreeMap<>();
        shares.forEach(s -> map.put(s.memberId(), s.shareMinor()));
        return map;
    }

    @TestFactory
    Stream<DynamicTest> validVectors() {
        List<Map<String, Object>> vectors = JsonPath.read(VECTORS, "$.valid");
        return vectors.stream().map(vector -> DynamicTest.dynamicTest((String) vector.get("name"), () -> {
            long amount = asLong(vector.get("amountMinor"));
            List<Share> shares = SplitEngine.split(
                    amount, SplitType.valueOf((String) vector.get("splitType")), participants(vector));

            assertThat(shares.stream().mapToLong(Share::shareMinor).sum()).isEqualTo(amount);
            if (vector.containsKey("expectedEach")) {
                assertThat(shares).hasSize(participants(vector).size());
                assertThat(shares).allSatisfy(s -> assertThat(s.shareMinor()).isEqualTo(asLong(vector.get("expectedEach"))));
            } else {
                Map<Long, Long> expected = new TreeMap<>();
                List<Map<String, Object>> rows = JsonPath.read(vector, "$.expected");
                rows.forEach(r -> expected.put(asLong(r.get("memberId")), asLong(r.get("shareMinor"))));
                assertThat(byMember(shares)).isEqualTo(expected);
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> invalidVectors() {
        List<Map<String, Object>> vectors = JsonPath.read(VECTORS, "$.invalid");
        return vectors.stream().map(vector -> DynamicTest.dynamicTest("rejects: " + vector.get("name"), () ->
                assertThatThrownBy(() -> SplitEngine.split(
                                asLong(vector.get("amountMinor")),
                                SplitType.valueOf((String) vector.get("splitType")),
                                participants(vector)))
                        .isInstanceOf(SplitException.class)
                        .hasMessageMatching(".{10,}")));
    }

    @Test
    void rejectsMoreThanFiftyParticipants() {
        List<Participant> many = new ArrayList<>();
        for (long id = 1; id <= 51; id++) {
            many.add(new Participant(id, null));
        }
        assertThatThrownBy(() -> SplitEngine.split(100000, SplitType.EQUAL, many)).isInstanceOf(SplitException.class);
    }

    @Test
    void keepsTheEnteredValueAndTheInputOrder() {
        List<Share> shares = SplitEngine.split(
                10000, SplitType.SHARES, List.of(new Participant(9, 150L), new Participant(2, 100L)));
        assertThat(shares).containsExactly(new Share(9, 6000, 150L), new Share(2, 4000, 100L));
    }

    /**
     * For thousands of random splits: the shares add up exactly, each is within one paisa of
     * its true proportional value, and shuffling the participants changes nothing.
     */
    @Test
    void randomSplitsAlwaysAddUpAndAreFairToWithinOnePaisa() {
        Random random = new Random(20261125L);
        for (int run = 0; run < 5000; run++) {
            long amount = switch (run % 4) {
                case 0 -> 1 + random.nextInt(200);
                case 1 -> 1 + random.nextInt(10_000_000);
                case 2 -> SplitEngine.MAX_AMOUNT_MINOR - random.nextInt(1000);
                default -> 1 + (long) (random.nextDouble() * SplitEngine.MAX_AMOUNT_MINOR);
            };
            int n = 1 + random.nextInt(50);
            SplitType type = random.nextBoolean() ? SplitType.SHARES : SplitType.PERCENT;

            List<Participant> participants = new ArrayList<>();
            long[] weights = new long[n];
            if (type == SplitType.SHARES) {
                for (int i = 0; i < n; i++) {
                    weights[i] = 1 + random.nextInt(random.nextBoolean() ? 500 : 1_000_000);
                }
            } else {
                long remaining = SplitEngine.FULL_PERCENT;
                for (int i = 0; i < n - 1; i++) {
                    weights[i] = random.nextInt((int) remaining + 1);
                    remaining -= weights[i];
                }
                weights[n - 1] = remaining;
            }
            long totalWeight = 0;
            for (int i = 0; i < n; i++) {
                participants.add(new Participant(1000 + i, weights[i]));
                totalWeight += weights[i];
            }

            Map<Long, Long> shares = byMember(SplitEngine.split(amount, type, participants));

            long sum = shares.values().stream().mapToLong(Long::longValue).sum();
            assertThat(sum).as("sum for run %d", run).isEqualTo(amount);
            for (int i = 0; i < n; i++) {
                long share = shares.getOrDefault(1000L + i, 0L);
                // floor(amount * weight / total) <= share <= that floor + 1, checked with exact arithmetic.
                BigInteger floor = BigInteger.valueOf(amount).multiply(BigInteger.valueOf(weights[i]))
                        .divide(BigInteger.valueOf(totalWeight));
                assertThat(BigInteger.valueOf(share)).as("share %d of run %d", i, run)
                        .isBetween(floor, floor.add(BigInteger.ONE));
            }

            List<Participant> shuffled = new ArrayList<>(participants);
            Collections.shuffle(shuffled, random);
            assertThat(byMember(SplitEngine.split(amount, type, shuffled))).isEqualTo(shares);
        }
    }

    @Test
    void randomEqualSplitsDifferByAtMostOnePaisaBetweenPeople() {
        Random random = new Random(7L);
        for (int run = 0; run < 2000; run++) {
            long amount = 1 + (long) (random.nextDouble() * 5_000_000);
            int n = 1 + random.nextInt(50);
            List<Participant> participants = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                participants.add(new Participant(i + 1, null));
            }
            List<Share> shares = SplitEngine.split(amount, SplitType.EQUAL, participants);
            long max = shares.stream().mapToLong(Share::shareMinor).max().orElseThrow();
            long min = shares.size() == n ? shares.stream().mapToLong(Share::shareMinor).min().orElseThrow() : 0;
            assertThat(shares.stream().mapToLong(Share::shareMinor).sum()).isEqualTo(amount);
            assertThat(max - min).isLessThanOrEqualTo(1);
        }
    }
}
