package com.barabar.settlement;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A record that one member paid another. It moves no money; it only changes balances
 * (docs/ARCHITECTURE.md section 5.7). A settlement is never edited: a wrong one is deleted
 * and recorded again.
 */
@Entity
@Table(name = "settlements")
public class Settlement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long circleId;

    /** The payer. */
    @Column(nullable = false)
    private Long fromMemberId;

    /** The receiver. */
    @Column(nullable = false)
    private Long toMemberId;

    /** Paise. */
    @Column(nullable = false)
    private long amountMinor;

    @Column(nullable = false)
    private LocalDate settledOn;

    @Column(length = 200)
    private String note;

    @Column(nullable = false)
    private Long createdByMemberId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 36)
    private String idempotencyKey;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant deletedAt;

    protected Settlement() {
    }

    public Settlement(
            Long circleId,
            Long fromMemberId,
            Long toMemberId,
            long amountMinor,
            LocalDate settledOn,
            String note,
            Long createdByMemberId,
            String idempotencyKey,
            Instant now) {
        this.circleId = circleId;
        this.fromMemberId = fromMemberId;
        this.toMemberId = toMemberId;
        this.amountMinor = amountMinor;
        this.settledOn = settledOn;
        this.note = note;
        this.createdByMemberId = createdByMemberId;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = now;
    }

    public void softDelete(Instant now) {
        this.deletedAt = now;
    }

    public void restore() {
        this.deletedAt = null;
    }

    public Long getId() {
        return id;
    }

    public Long getCircleId() {
        return circleId;
    }

    public Long getFromMemberId() {
        return fromMemberId;
    }

    public Long getToMemberId() {
        return toMemberId;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public LocalDate getSettledOn() {
        return settledOn;
    }

    public String getNote() {
        return note;
    }

    public Long getCreatedByMemberId() {
        return createdByMemberId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }
}
