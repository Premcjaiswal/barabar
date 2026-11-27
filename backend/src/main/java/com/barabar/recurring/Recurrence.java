package com.barabar.recurring;

import com.barabar.recurring.RecurringExpense.Frequency;
import java.time.LocalDate;
import java.time.YearMonth;

/** The date arithmetic of repeating expenses. Pure functions, so every calendar corner can be tested. */
public final class Recurrence {

    private Recurrence() {
    }

    /**
     * The occurrence after {@code current}. Weekly is seven days on. Monthly is the anchor day
     * of the following month, or that month's last day when it is shorter: an anchor of 31
     * gives 31 Jan, 28 (or 29) Feb, 31 Mar, 30 Apr.
     */
    public static LocalDate next(LocalDate current, Frequency frequency, Integer anchorDay) {
        if (frequency == Frequency.WEEKLY) {
            return current.plusWeeks(1);
        }
        YearMonth following = YearMonth.from(current).plusMonths(1);
        int anchor = anchorDay != null ? anchorDay : current.getDayOfMonth();
        return following.atDay(Math.min(anchor, following.lengthOfMonth()));
    }

    /** The first occurrence, counting from {@code from}, that is not before {@code notBefore}. */
    public static LocalDate firstOnOrAfter(LocalDate from, LocalDate notBefore, Frequency frequency, Integer anchorDay) {
        LocalDate date = from;
        while (date.isBefore(notBefore)) {
            date = next(date, frequency, anchorDay);
        }
        return date;
    }
}
