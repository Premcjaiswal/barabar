package com.barabar.expense;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One person's share of one expense. */
@Entity
@Table(name = "expense_splits")
public class ExpenseSplit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long expenseId;

    /** Always copied from the expense, never taken from a request. */
    @Column(nullable = false)
    private Long circleId;

    @Column(nullable = false)
    private Long memberId;

    /** Paise, computed by the split engine. */
    @Column(nullable = false)
    private long shareMinor;

    /** What the person entered for this member, kept so the edit form can show it again. */
    private Long splitValue;

    protected ExpenseSplit() {
    }

    public ExpenseSplit(Expense expense, Long memberId, long shareMinor, Long splitValue) {
        this.expenseId = expense.getId();
        this.circleId = expense.getCircleId();
        this.memberId = memberId;
        this.shareMinor = shareMinor;
        this.splitValue = splitValue;
    }

    public Long getExpenseId() {
        return expenseId;
    }

    public Long getMemberId() {
        return memberId;
    }

    public long getShareMinor() {
        return shareMinor;
    }

    public Long getSplitValue() {
        return splitValue;
    }
}
