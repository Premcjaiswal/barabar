package com.barabar.member;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Someone in a circle. A member may have no user account yet (a "placeholder" added by name),
 * and all money in later phases refers to members, never directly to users. That is what lets
 * a person be included in expenses before they sign up.
 */
@Entity
@Table(name = "circle_members")
public class CircleMember {

    public enum Role {
        ADMIN,
        MEMBER
    }

    public enum Status {
        ACTIVE,
        LEFT,
        REMOVED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long circleId;

    /** Null for a placeholder. */
    private Long userId;

    @Column(nullable = false, length = 80)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(nullable = false)
    private Instant joinedAt;

    private Instant leftAt;

    protected CircleMember() {
    }

    private CircleMember(Long circleId, Long userId, String displayName, Role role, Instant now) {
        this.circleId = circleId;
        this.userId = userId;
        this.displayName = displayName;
        this.role = role;
        this.status = Status.ACTIVE;
        this.joinedAt = now;
    }

    public static CircleMember founder(Long circleId, Long userId, String displayName, Instant now) {
        return new CircleMember(circleId, userId, displayName, Role.ADMIN, now);
    }

    public static CircleMember placeholder(Long circleId, String displayName, Instant now) {
        return new CircleMember(circleId, null, displayName, Role.MEMBER, now);
    }

    public Long getId() {
        return id;
    }

    public Long getCircleId() {
        return circleId;
    }

    public Long getUserId() {
        return userId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Role getRole() {
        return role;
    }

    public Status getStatus() {
        return status;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    public boolean hasAccount() {
        return userId != null;
    }

    public void rename(String displayName) {
        this.displayName = displayName;
    }

    public void changeRole(Role role) {
        this.role = role;
    }

    /** The real person claims this placeholder. Their history in the circle is now theirs. */
    public void linkUser(Long userId, Instant now) {
        this.userId = userId;
        this.joinedAt = now;
    }

    /** Detaches a departed row from its user so that user can hold a different row in this circle. */
    public void unlinkUser() {
        this.userId = null;
    }

    public void depart(Status departedStatus, Instant now) {
        this.status = departedStatus;
        this.role = Role.MEMBER;
        this.leftAt = now;
    }

    public void reactivate(Instant now) {
        this.status = Status.ACTIVE;
        this.role = Role.MEMBER;
        this.leftAt = null;
        this.joinedAt = now;
    }
}
