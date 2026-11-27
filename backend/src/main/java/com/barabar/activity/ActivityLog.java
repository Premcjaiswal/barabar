package com.barabar.activity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One line of a circle's history. Append-only: rows are never updated. */
@Entity
@Table(name = "activity_logs")
public class ActivityLog {

    /** Grows with each phase; the full list is in docs/DATABASE_SCHEMA.md section 3.12. */
    public enum Type {
        CIRCLE_CREATED,
        CIRCLE_UPDATED,
        MEMBER_ADDED,
        MEMBER_JOINED,
        MEMBER_RENAMED,
        MEMBER_ROLE_CHANGED,
        MEMBER_LEFT,
        MEMBER_REMOVED,
        ACCOUNT_DELETED,
        EXPENSE_ADDED,
        EXPENSE_UPDATED,
        EXPENSE_DELETED,
        EXPENSE_RESTORED,
        SETTLEMENT_RECORDED,
        SETTLEMENT_DELETED,
        SETTLEMENT_RESTORED,
        RECURRING_CREATED,
        RECURRING_UPDATED,
        RECURRING_PAUSED,
        RECURRING_RESUMED,
        RECURRING_ENDED,
        RECURRING_NEEDS_ATTENTION,
        RECURRING_DELETED
    }

    public enum EntityType {
        CIRCLE,
        MEMBER,
        EXPENSE,
        SETTLEMENT,
        RECURRING
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long circleId;

    private Long actorMemberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private Type type;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private EntityType entityType;

    /** Deliberately not a foreign key, so an entry outlives the thing it describes. */
    private Long entityId;

    /** A small JSON snapshot for display, written by {@link ActivityService}. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String details;

    @Column(nullable = false)
    private Instant createdAt;

    protected ActivityLog() {
    }

    ActivityLog(Long circleId, Long actorMemberId, Type type, EntityType entityType, Long entityId, String details,
            Instant now) {
        this.circleId = circleId;
        this.actorMemberId = actorMemberId;
        this.type = type;
        this.entityType = entityType;
        this.entityId = entityId;
        this.details = details;
        this.createdAt = now;
    }

    public Long getId() {
        return id;
    }

    public Long getCircleId() {
        return circleId;
    }

    public Long getActorMemberId() {
        return actorMemberId;
    }

    public EntityType getEntityType() {
        return entityType;
    }

    public Long getEntityId() {
        return entityId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Type getType() {
        return type;
    }

    public String getDetails() {
        return details;
    }
}
