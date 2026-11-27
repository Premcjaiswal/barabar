package com.barabar.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "users")
public class User {

    public enum Status {
        ACTIVE,
        DELETED
    }

    /** What a deleted account, and its member rows, are called from then on. */
    public static final String DELETED_NAME = "Deleted user";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 80)
    private String name;

    /** Always stored trimmed and lower-case. */
    @Column(nullable = false, length = 254)
    private String email;

    /** BCrypt hash, or null for an account that signs in only with Google. */
    @Column(length = 100)
    private String passwordHash;

    @Column(length = 64)
    private String googleSub;

    private Instant emailVerifiedAt;

    @Column(length = 20)
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    /** Copied into every access token. Raising it ends all sessions at once. */
    @Column(nullable = false)
    private int sessionEpoch;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    private Instant deletedAt;

    protected User() {
    }

    public User(String name, String email, Instant now) {
        this.name = name;
        this.email = email;
        this.status = Status.ACTIVE;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getGoogleSub() {
        return googleSub;
    }

    public Instant getEmailVerifiedAt() {
        return emailVerifiedAt;
    }

    public String getPhone() {
        return phone;
    }

    public Status getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }

    public boolean hasPassword() {
        return passwordHash != null;
    }

    public void setPasswordHash(String passwordHash, Instant now) {
        this.passwordHash = passwordHash;
        this.updatedAt = now;
    }

    public int getSessionEpoch() {
        return sessionEpoch;
    }

    /**
     * Makes every access token issued so far worthless, whether or not it has expired. Called
     * together with revoking the refresh tokens whenever everyone else must lose access.
     */
    public void endAllSessions(Instant now) {
        this.sessionEpoch++;
        this.updatedAt = now;
    }

    public void clearPassword(Instant now) {
        this.passwordHash = null;
        this.updatedAt = now;
    }

    public void linkGoogle(String googleSub, Instant now) {
        this.googleSub = googleSub;
        this.updatedAt = now;
    }

    public void rename(String name, Instant now) {
        this.name = name;
        this.updatedAt = now;
    }

    /** @param phone an E.164 number, or null for none */
    public void setPhone(String phone, Instant now) {
        this.phone = phone;
        this.updatedAt = now;
    }

    /**
     * Erases everything personal and closes the account (docs/DATABASE_SCHEMA.md section 3.1).
     * The row stays, so the member rows and circles that point at it remain valid.
     */
    public void anonymise(Instant now) {
        this.name = DELETED_NAME;
        this.email = "deleted-" + id + "@invalid";
        this.passwordHash = null;
        this.googleSub = null;
        this.phone = null;
        this.emailVerifiedAt = null;
        this.status = Status.DELETED;
        this.deletedAt = now;
        this.updatedAt = now;
    }

    /** Marks the email as verified. Does nothing if it already is. */
    public void markEmailVerified(Instant now) {
        if (emailVerifiedAt == null) {
            emailVerifiedAt = now;
            updatedAt = now;
        }
    }
}
