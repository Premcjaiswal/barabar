package com.barabar.invitation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A single-use link that lets a real person claim one placeholder member.
 * Only the SHA-256 of the token is stored; the link itself is shown once, when created.
 */
@Entity
@Table(name = "invitations")
public class Invitation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long circleId;

    @Column(nullable = false)
    private Long memberId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 64)
    private String tokenHash;

    @Column(nullable = false)
    private Long createdByMemberId;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant acceptedAt;

    private Long acceptedByUserId;

    private Instant revokedAt;

    @Column(nullable = false)
    private Instant createdAt;

    protected Invitation() {
    }

    public Invitation(Long circleId, Long memberId, String tokenHash, Long createdByMemberId, Instant expiresAt,
            Instant now) {
        this.circleId = circleId;
        this.memberId = memberId;
        this.tokenHash = tokenHash;
        this.createdByMemberId = createdByMemberId;
        this.expiresAt = expiresAt;
        this.createdAt = now;
    }

    public Long getCircleId() {
        return circleId;
    }

    public Long getMemberId() {
        return memberId;
    }

    public Long getCreatedByMemberId() {
        return createdByMemberId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public boolean isUsableAt(Instant now) {
        return acceptedAt == null && revokedAt == null && expiresAt.isAfter(now);
    }

    public void accept(Long userId, Instant now) {
        this.acceptedAt = now;
        this.acceptedByUserId = userId;
    }
}
