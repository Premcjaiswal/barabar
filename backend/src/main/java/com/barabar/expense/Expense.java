package com.barabar.expense;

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

@Entity
@Table(name = "expenses")
public class Expense {

    public enum Category {
        FOOD,
        TRAVEL,
        HOME,
        SHOPPING,
        ENTERTAINMENT,
        OTHER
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

    @Column(nullable = false)
    private LocalDate expenseDate;

    @Column(length = 500)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private SplitType splitType;

    /** The repeating template that created this expense, if one did. Set only by the server. */
    private Long recurringId;

    @Column(nullable = false)
    private Long createdByMemberId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 36)
    private String idempotencyKey;

    /** Incremented on every edit, so two people editing at once cannot silently overwrite each other. */
    @Version
    @Column(nullable = false)
    private int version;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    private Instant deletedAt;

    private Long deletedByMemberId;

    protected Expense() {
    }

    public Expense(Long circleId, Long createdByMemberId, String idempotencyKey, Instant now) {
        this.circleId = circleId;
        this.createdByMemberId = createdByMemberId;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void setDetails(
            String description,
            long amountMinor,
            Long paidByMemberId,
            Category category,
            LocalDate expenseDate,
            String note,
            SplitType splitType,
            Instant now) {
        this.description = description;
        this.amountMinor = amountMinor;
        this.paidByMemberId = paidByMemberId;
        this.category = category;
        this.expenseDate = expenseDate;
        this.note = note;
        this.splitType = splitType;
        this.updatedAt = now;
    }

    public void linkToRecurring(Long recurringId) {
        this.recurringId = recurringId;
    }

    /** From now on this is an ordinary expense, with no tie to the template that created it. */
    public void detachFromRecurring() {
        this.recurringId = null;
    }

    public Long getRecurringId() {
        return recurringId;
    }

    public void softDelete(Long byMemberId, Instant now) {
        this.deletedAt = now;
        this.deletedByMemberId = byMemberId;
        this.updatedAt = now;
    }

    public void restore(Instant now) {
        this.deletedAt = null;
        this.deletedByMemberId = null;
        this.updatedAt = now;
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

    public LocalDate getExpenseDate() {
        return expenseDate;
    }

    public String getNote() {
        return note;
    }

    public SplitType getSplitType() {
        return splitType;
    }

    public Long getCreatedByMemberId() {
        return createdByMemberId;
    }

    public int getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }
}
