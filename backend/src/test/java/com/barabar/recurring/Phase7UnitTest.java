package com.barabar.recurring;

import static org.assertj.core.api.Assertions.assertThat;

import com.barabar.export.Csv;
import com.barabar.insight.InsightServiceTestAccess;
import com.barabar.recurring.RecurringExpense.Frequency;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The pure pieces of Phase 7: recurrence dates, percentage rounding and CSV cells. No database. */
class Phase7UnitTest {

    private static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }

    /** The first {@code count} dates of a schedule, starting with {@code start} itself. */
    private static List<String> schedule(String start, Frequency frequency, Integer anchor, int count) {
        List<String> dates = new ArrayList<>();
        LocalDate date = d(start);
        for (int i = 0; i < count; i++) {
            dates.add(date.toString());
            date = Recurrence.next(date, frequency, anchor);
        }
        return dates;
    }

    @Nested
    class RecurrenceDates {

        @Test
        void weeklyIsSevenDaysOnAcrossMonthsYearsAndLeapDays() {
            assertThat(schedule("2026-12-21", Frequency.WEEKLY, null, 4))
                    .containsExactly("2026-12-21", "2026-12-28", "2027-01-04", "2027-01-11");
            assertThat(schedule("2028-02-22", Frequency.WEEKLY, null, 3))
                    .containsExactly("2028-02-22", "2028-02-29", "2028-03-07");
        }

        @Test
        void monthlyOnThe31stUsesTheLastDayOfShorterMonthsAndReturnsToThe31st() {
            assertThat(schedule("2026-12-31", Frequency.MONTHLY, 31, 7)).containsExactly(
                    "2026-12-31", "2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30", "2027-05-31", "2027-06-30");
        }

        @Test
        void februaryHas29DaysInALeapYear() {
            assertThat(schedule("2028-01-31", Frequency.MONTHLY, 31, 3))
                    .containsExactly("2028-01-31", "2028-02-29", "2028-03-31");
            assertThat(schedule("2027-12-30", Frequency.MONTHLY, 30, 4))
                    .containsExactly("2027-12-30", "2028-01-30", "2028-02-29", "2028-03-30");
            // 2100 is not a leap year.
            assertThat(Recurrence.next(d("2100-01-29"), Frequency.MONTHLY, 29)).isEqualTo(d("2100-02-28"));
        }

        @Test
        void anOrdinaryDayOfTheMonthStaysPut() {
            assertThat(schedule("2026-11-05", Frequency.MONTHLY, 5, 4))
                    .containsExactly("2026-11-05", "2026-12-05", "2027-01-05", "2027-02-05");
        }

        @Test
        void withoutAnAnchorTheCurrentDayIsUsed() {
            assertThat(Recurrence.next(d("2026-11-25"), Frequency.MONTHLY, null)).isEqualTo(d("2026-12-25"));
        }

        @Test
        void theAnchorIsNotLostAfterAShortMonth() {
            // The danger: after running on 28 Feb, a naive "same day next month" would settle on the 28th for ever.
            LocalDate february = Recurrence.next(d("2027-01-31"), Frequency.MONTHLY, 31);
            assertThat(february).isEqualTo(d("2027-02-28"));
            assertThat(Recurrence.next(february, Frequency.MONTHLY, 31)).isEqualTo(d("2027-03-31"));
        }

        @Test
        void skippingForwardLandsOnTheFirstOccurrenceNotBeforeTheGivenDay() {
            assertThat(Recurrence.firstOnOrAfter(d("2026-11-04"), d("2026-11-25"), Frequency.WEEKLY, null))
                    .isEqualTo(d("2026-11-25"));
            assertThat(Recurrence.firstOnOrAfter(d("2026-11-04"), d("2026-11-26"), Frequency.WEEKLY, null))
                    .isEqualTo(d("2026-12-02"));
            assertThat(Recurrence.firstOnOrAfter(d("2026-08-31"), d("2027-02-10"), Frequency.MONTHLY, 31))
                    .isEqualTo(d("2027-02-28"));
            // Already in the future: left alone.
            assertThat(Recurrence.firstOnOrAfter(d("2027-05-01"), d("2026-11-25"), Frequency.MONTHLY, 1))
                    .isEqualTo(d("2027-05-01"));
        }
    }

    @Nested
    class Percentages {

        private int[] points(long... amounts) {
            return InsightServiceTestAccess.basisPoints(amounts);
        }

        @Test
        void addUpToExactlyOneHundredPercent() {
            assertThat(points(1, 1, 1)).containsExactly(3334, 3333, 3333);
            assertThat(points(520000, 300000, 117750, 0, 0, 0)).containsExactly(5545, 3199, 1256, 0, 0, 0);
            assertThat(points(1, 2)).containsExactly(3333, 6667);
            assertThat(points(7)).containsExactly(10000);
        }

        @Test
        void theLeftoverGoesToTheLargestFractionsAndToTheEarlierOnATie() {
            // Six equal amounts: 1666.67 each; four of them must take the extra point.
            assertThat(points(5, 5, 5, 5, 5, 5)).containsExactly(1667, 1667, 1667, 1667, 1666, 1666);
            // 0.5 + 99.5: the fractions are 0 and 0, nothing left over.
            assertThat(points(1, 199)).containsExactly(50, 9950);
        }

        @Test
        void nothingToDivideGivesAllZeros() {
            assertThat(points(0, 0, 0)).containsExactly(0, 0, 0);
            assertThat(points()).isEmpty();
        }

        @Test
        void randomAmountsAlwaysTotalTenThousandAndStayWithinOnePointOfTheTruth() {
            Random random = new Random(7);
            for (int round = 0; round < 3000; round++) {
                long[] amounts = new long[1 + random.nextInt(6)];
                long total = 0;
                for (int i = 0; i < amounts.length; i++) {
                    amounts[i] = random.nextInt(4) == 0 ? 0 : random.nextLong(1, 10_000_000_000L);
                    total += amounts[i];
                }
                int[] result = points(amounts);
                if (total == 0) {
                    assertThat(result).containsOnly(0);
                    continue;
                }
                int sum = 0;
                for (int i = 0; i < amounts.length; i++) {
                    sum += result[i];
                    double exact = amounts[i] * 10000.0 / total;
                    assertThat((double) result[i]).isBetween(Math.floor(exact) - 0.001, Math.floor(exact) + 1.001);
                    if (amounts[i] == 0) {
                        assertThat(result[i]).isZero();
                    }
                }
                assertThat(sum).isEqualTo(10000);
            }
        }
    }

    @Nested
    class CsvCells {

        @Test
        void plainTextIsLeftAlone() {
            assertThat(Csv.text("Dinner at the shack")).isEqualTo("Dinner at the shack");
            assertThat(Csv.text("₹ चाय with आशा")).isEqualTo("₹ चाय with आशा");
            assertThat(Csv.text("")).isEmpty();
            assertThat(Csv.text(null)).isEmpty();
        }

        @Test
        void commasQuotesAndLineBreaksAreQuoted() {
            assertThat(Csv.text("Rent, November")).isEqualTo("\"Rent, November\"");
            assertThat(Csv.text("The \"good\" place")).isEqualTo("\"The \"\"good\"\" place\"");
            assertThat(Csv.text("line one\nline two")).isEqualTo("\"line one\nline two\"");
            assertThat(Csv.text("a\r\nb")).isEqualTo("\"a\r\nb\"");
        }

        @ParameterizedTest
        @CsvSource(quoteCharacter = '`', value = {
            "`=1+1`,                         `'=1+1`",
            "`=HYPERLINK(\"http://x\")`,     `\"'=HYPERLINK(\"\"http://x\"\")\"`",
            "`+91 98765`,                    `'+91 98765`",
            "`-5 refund`,                    `'-5 refund`",
            "`@asha`,                        `'@asha`",
            "`=cmd|' /C calc'!A0`,           `'=cmd|' /C calc'!A0`",
        })
        void cellsThatASpreadsheetWouldRunAsFormulasAreDefused(String input, String expected) {
            assertThat(Csv.text(input)).isEqualTo(expected);
        }

        @Test
        void aLeadingTabOrCarriageReturnCannotSmuggleAFormulaIn() {
            assertThat(Csv.text("\t=1+1")).isEqualTo("'\t=1+1");
            assertThat(Csv.text("\r=1+1")).isEqualTo("\"'\r=1+1\"");
        }

        @Test
        void aSignInTheMiddleIsHarmlessAndUntouched() {
            assertThat(Csv.text("Tea + snacks")).isEqualTo("Tea + snacks");
            assertThat(Csv.text("a=b")).isEqualTo("a=b");
        }

        @Test
        void linesEndTheWaySpreadsheetsExpect() {
            assertThat(Csv.line("a", "b", "")).isEqualTo("a,b,\r\n");
        }
    }
}
