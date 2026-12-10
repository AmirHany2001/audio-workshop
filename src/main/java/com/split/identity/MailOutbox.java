package com.split.identity;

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
 * One e-mail that must be sent ("outbox"). It is written in the same transaction as the change that needs the mail,
 * so the mail cannot be lost by a crash. Maps to "mail_outbox" (V3__email_tokens_and_mail_outbox.sql).
 */
@Entity
@Table(name = "mail_outbox")
class MailOutbox {

    private static final int MAX_ERROR_LENGTH = 200;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false, length = 30)
    private MailOutboxType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private MailOutboxStatus status = MailOutboxStatus.PENDING;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    /** Filled by the database default (now()). */
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    protected MailOutbox() {
    }

    MailOutbox(Long userId, MailOutboxType type, Instant now) {
        this.userId = userId;
        this.type = type;
        this.nextAttemptAt = now;
    }

    Long getId() {
        return id;
    }

    Long getUserId() {
        return userId;
    }

    MailOutboxType getType() {
        return type;
    }

    MailOutboxStatus getStatus() {
        return status;
    }

    int getAttempts() {
        return attempts;
    }

    Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    /** A worker takes the row: counts the attempt and pushes next_attempt_at ahead (the lease). */
    void claim(Instant leaseUntil) {
        attempts++;
        nextAttemptAt = leaseUntil;
    }

    void markSent(Instant now) {
        status = MailOutboxStatus.SENT;
        sentAt = now;
        lastError = null;
    }

    void retryAt(Instant when, String reason) {
        nextAttemptAt = when;
        lastError = shorten(reason);
    }

    void fail(String reason) {
        status = MailOutboxStatus.FAILED;
        lastError = shorten(reason);
    }

    private static String shorten(String reason) {
        if (reason == null) {
            return null;
        }
        return reason.length() <= MAX_ERROR_LENGTH ? reason : reason.substring(0, MAX_ERROR_LENGTH);
    }
}
