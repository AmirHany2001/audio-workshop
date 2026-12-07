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

/** Proof that a user accepted one version of one document. Maps to user_consents. */
@Entity
@Table(name = "user_consents")
public class UserConsent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // A plain id, not a @ManyToOne: we only ever write this row, we never navigate from it to the user.
    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "document", nullable = false, length = 20, updatable = false)
    private ConsentDocument document;

    @Column(name = "version", nullable = false, length = 20, updatable = false)
    private String version;

    // The database fills it (DEFAULT now()), so we never write it.
    @Column(name = "accepted_at", insertable = false, updatable = false)
    private Instant acceptedAt;

    protected UserConsent() {
    }

    public UserConsent(Long userId, ConsentDocument document, String version) {
        this.userId = userId;
        this.document = document;
        this.version = version;
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public ConsentDocument getDocument() {
        return document;
    }

    public String getVersion() {
        return version;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }
}
