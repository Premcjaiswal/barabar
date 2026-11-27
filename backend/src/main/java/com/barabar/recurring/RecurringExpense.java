package com.barabar.recurring;

import com.barabar.expense.Expense.Category;
import com.barabar.split.SplitEngine.SplitType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A repeating expense: everything needed to create an expense, plus a schedule
 * (docs/ARCHITECTURE.md section 5.8). Changing it affects future occurrences only;
 * the expenses it has already created are ordinary expenses.
 */
@Entity
@Table(name = "recurring_expenses")
public class RecurringExpense {

    public enum Frequency {
        WEEKLY,
        MONTHLY
    }

    public enum Status {
        ACTIVE,
        PAUSED,
        ENDED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long circleId;

    @Column(nullable = false, length = 120)
    private String description;

    /** Paise. */
    @Column(nullable = false)
    private long amountMinor;

    @Column(nullable = false)
    private Long paidByMemberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Category category;

    @Column(length = 500)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private SplitType splitType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Frequency frequency;

    /** Monthly only: the day of the month. A 31 runs on the last day of shorter months. */
    @JdbcTypeCode(SqlTypes.TINYINT)
    private Integer anchorDay;

    @Column(nullable = false)
    private LocalDate startDate;

    /** The date of the next expense to create. */
    @Column(nullable = false)
    private LocalDate nextRunDate;

    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    /** True when the system paused it because someone in it is no longer in the circle. */
    @Column(nullable = false)
    private boolean needsAttention;

    @Column(nullable = false)
    private Long createdByMemberId;

    @Version
    @Column(nullable = false)
    private int version;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected RecurringExpense() {
    }

    public RecurringExpense(Long circleId, Long createdByMemberId, LocalDate startDate, Instant now) {
        this.circleId = circleId;
        this.createdByMemberId = createdByMemberId;
        this.startDate = startDate;
        this.nextRunDate = startDate;
        this.status = Status.ACTIVE;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void setDetails(
            String description, long amountMinor, Long paidByMemberId, Category category, String note,
            SplitType splitType, Frequency frequency, LocalDate endDate, Instant now) {
        this.description = description;
        this.amountMinor = amountMinor;
        this.paidByMemberId = paidByMemberId;
        this.category = category;
        this.note = note;
        this.splitType = splitType;
        this.frequency = frequency;
        // The anchor follows the next occurrence, so a monthly schedule keeps falling on that day.
        this.anchorDay = frequency == Frequency.MONTHLY ? Integer.valueOf(anchorFor()) : null;
        this.endDate = endDate;
        this.updatedAt = now;
    }

    private int anchorFor() {
        // Keep an existing anchor (a 31st that last ran on 28 Feb must return to the 31st).
        return anchorDay != null ? anchorDay : nextRunDate.getDayOfMonth();
    }

    /** Moves on to the occurrence after the one just created. */
    public void advance(Instant now) {
        this.nextRunDate = Recurrence.next(nextRunDate, frequency, anchorDay);
        this.updatedAt = now;
    }

    /** Skips occurrences that are already in the past, without creating them. */
    public void skipTo(LocalDate today, Instant now) {
        this.nextRunDate = Recurrence.firstOnOrAfter(nextRunDate, today, frequency, anchorDay);
        this.updatedAt = now;
    }

    public void pause(boolean needsAttention, Instant now) {
        this.status = Status.PAUSED;
        this.needsAttention = needsAttention;
        this.updatedAt = now;
    }

    public void activate(Instant now) {
        this.status = Status.ACTIVE;
        this.needsAttention = false;
        this.updatedAt = now;
    }

    public void end(Instant now) {
        this.status = Status.ENDED;
        this.needsAttention = false;
        this.updatedAt = now;
    }

    public void clearAttention() {
        this.needsAttention = false;
    }

    /** True when there is nothing left to create: the next occurrence would fall after the end date. */
    public boolean isPastEnd() {
        return endDate != null && nextRunDate.isAfter(endDate);
    }

    public Long getId() {
        return id;
    }

    public Long getCircleId() {
        return circleId;
    }

    public String getDescription() {
        return description;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public Long getPaidByMemberId() {
        return paidByMemberId;
    }

    public Category getCategory() {
        return category;
    }

    public String getNote() {
        return note;
    }

    public SplitType getSplitType() {
        return splitType;
    }

    public Frequency getFrequency() {
        return frequency;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getNextRunDate() {
        return nextRunDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public Status getStatus() {
        return status;
    }

    public boolean isNeedsAttention() {
        return needsAttention;
    }

    public Long getCreatedByMemberId() {
        return createdByMemberId;
    }

    public int getVersion() {
        return version;
    }
}
