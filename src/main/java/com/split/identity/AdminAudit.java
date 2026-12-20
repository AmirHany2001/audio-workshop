package com.split.identity;

import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The record of what the administrator did. It joins the caller's transaction when there is one, so an action and its
 * line are saved together. The target's e-mail is copied in because the account may be deleted afterwards. A reason is
 * free text written by the admin; nothing secret is ever stored here.
 */
@Component
class AdminAudit {

    record Line(long id, String action, Long targetUserId, String targetEmail, String reason, Instant createdAt,
            String adminEmail) {
    }

    private final JdbcClient jdbc;

    AdminAudit(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void record(long adminId, String action, Long targetUserId, String targetEmail, String reason) {
        jdbc.sql("""
                        INSERT INTO admin_audit_log (admin_id, action, target_user_id, target_email, reason)
                        VALUES (:admin, :action, :target, :email, :reason)
                        """)
                .param("admin", adminId).param("action", action).param("target", targetUserId)
                .param("email", targetEmail).param("reason", reason).update();
    }

    List<Line> page(int page, int size) {
        return jdbc.sql("""
                        SELECT l.id, l.action, l.target_user_id, l.target_email, l.reason, l.created_at,
                               a.email AS admin_email
                          FROM admin_audit_log l LEFT JOIN users a ON a.id = l.admin_id
                         ORDER BY l.created_at DESC, l.id DESC
                         LIMIT :size OFFSET :offset
                        """)
                .param("size", size).param("offset", (long) page * size)
                .query((rs, n) -> new Line(rs.getLong("id"), rs.getString("action"),
                        (Long) rs.getObject("target_user_id"), rs.getString("target_email"), rs.getString("reason"),
                        rs.getTimestamp("created_at").toInstant(), rs.getString("admin_email")))
                .list();
    }

    long count() {
        return jdbc.sql("SELECT count(*) FROM admin_audit_log").query(Long.class).single();
    }
}
