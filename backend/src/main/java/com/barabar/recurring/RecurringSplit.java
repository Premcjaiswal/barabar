package com.barabar.recurring;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One person in a repeating expense's split, with what was entered for them. Shares are computed per occurrence. */
@Entity
@Table(name = "recurring_expense_splits")
public class RecurringSplit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long recurringId;

    /** Always copied from the template, never taken from a request. */
    @Column(nullable = false)
    private Long circleId;

    @Column(nullable = false)
    private Long memberId;

    private Long splitValue;

    protected RecurringSplit() {
    }

    public RecurringSplit(RecurringExpense template, Long memberId, Long splitValue) {
        this.recurringId = template.getId();
        this.circleId = template.getCircleId();
        this.memberId = memberId;
        this.splitValue = splitValue;
    }

    public Long getRecurringId() {
        return recurringId;
    }

    public Long getMemberId() {
        return memberId;
    }

    public Long getSplitValue() {
        return splitValue;
    }
}
