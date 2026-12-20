package com.split.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * A person who can sign in. Written by hand on purpose (no Lombok) so every line Hibernate needs is visible.
 * Maps to the "users" table created in V1__identity_core.sql.
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)   // the database generates the id
    private Long id;

    @Column(name = "email", nullable = false, length = 254)
    private String email;

    @Column(name = "password_hash", length = 100)
    private String passwordHash;

    @Column(name = "google_sub")
    private String googleSub;

    @Enumerated(EnumType.STRING)                          // store "USER", not a number
    @Column(name = "role", nullable = false, length = 10)
    private Role role = Role.USER;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private UserStatus status = UserStatus.ACTIVE;

    @Column(name = "suspended_until")
    private Instant suspendedUntil;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "failed_login_count", nullable = false)
    private int failedLoginCount;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "invite_code_id")
    private Long inviteCodeId;

    @Column(name = "preferred_language", nullable = false, length = 2)
    private String preferredLanguage = "en";

    @Column(name = "max_clips_override")
    private Integer maxClipsOverride;

    @Column(name = "max_bytes_override")
    private Long maxBytesOverride;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    /** Required by Hibernate. Protected so application code cannot create an empty user by accident. */
    protected User() {
    }

    /** Creates an account. At least one of passwordHash and googleSub must be set (the database enforces it). */
    public User(String email, String passwordHash, String googleSub) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.googleSub = googleSub;
    }

    @PreUpdate
    void touch() {
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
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

    public Role getRole() {
        return role;
    }

    public UserStatus getStatus() {
        return status;
    }

    public void setStatus(UserStatus status) {
        this.status = status;
    }

    /** For accounts created with a verified identity (Google): the address is proven from the start. */
    public void setEmailVerifiedAt(Instant emailVerifiedAt) {
        this.emailVerifiedAt = emailVerifiedAt;
    }

    /** While SUSPENDED: when it lifts itself. Null means until the administrator lifts it. */
    public Instant getSuspendedUntil() {
        return suspendedUntil;
    }

    public Instant getEmailVerifiedAt() {
        return emailVerifiedAt;
    }

    public int getFailedLoginCount() {
        return failedLoginCount;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public Long getInviteCodeId() {
        return inviteCodeId;
    }

    public String getPreferredLanguage() {
        return preferredLanguage;
    }

    /** "ar" or "en" (the database CHECK rejects anything else). */
    public void setPreferredLanguage(String preferredLanguage) {
        this.preferredLanguage = preferredLanguage;
    }

    public void setInviteCodeId(Long inviteCodeId) {
        this.inviteCodeId = inviteCodeId;
    }

    public Integer getMaxClipsOverride() {
        return maxClipsOverride;
    }

    public Long getMaxBytesOverride() {
        return maxBytesOverride;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
