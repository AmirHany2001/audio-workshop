package com.split.identity;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The list of banned e-mail addresses. Separate from the users table on purpose: deleting an account must not let the
 * same address register again. Matching ignores case ("A@x.com" = "a@x.com").
 */
@Component
class BannedEmails {

    record Entry(long id, String email, String reason, java.time.Instant createdAt) {
    }

    private final JdbcClient jdbc;

    BannedEmails(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    boolean isBanned(String email) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM banned_emails WHERE lower(email) = lower(:e))")
                .param("e", email.trim()).query(Boolean.class).single();
    }

    /** Idempotent: banning an address twice keeps the first entry. */
    void add(String email, String reason, long adminId) {
        jdbc.sql("""
                        INSERT INTO banned_emails (email, reason, banned_by) VALUES (:e, :r, :a)
                        ON CONFLICT (lower(email)) DO NOTHING
                        """)
                .param("e", email.trim()).param("r", reason).param("a", adminId).update();
    }

    Optional<Entry> find(long id) {
        return jdbc.sql("SELECT id, email, reason, created_at FROM banned_emails WHERE id = :id")
                .param("id", id).query(BannedEmails::map).optional();
    }

    void remove(long id) {
        jdbc.sql("DELETE FROM banned_emails WHERE id = :id").param("id", id).update();
    }

    List<Entry> list() {
        return jdbc.sql("SELECT id, email, reason, created_at FROM banned_emails ORDER BY created_at DESC")
                .query(BannedEmails::map).list();
    }

    private static Entry map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Entry(rs.getLong("id"), rs.getString("email"), rs.getString("reason"),
                rs.getTimestamp("created_at").toInstant());
    }
}
