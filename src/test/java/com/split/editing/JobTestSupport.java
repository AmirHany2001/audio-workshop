package com.split.editing;

import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Inserts users, clips and jobs straight with SQL, so a test does not depend on the code it is testing. */
final class JobTestSupport {

    private JobTestSupport() {
    }

    static void clean(JdbcClient jdbc) {
        jdbc.sql("DELETE FROM edit_jobs").update();
        jdbc.sql("DELETE FROM clips").update();
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
    }

    static long user(JdbcClient jdbc, String email) {
        return jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES (:e, 'x', now()) RETURNING id")
                .param("e", email).query(Long.class).single();
    }

    static UUID clip(JdbcClient jdbc, long ownerId, String state) {
        return jdbc.sql("""
                INSERT INTO clips (owner_id, state, title, original_filename, quota_bytes, source_key,
                                   source_duration_ms, output_key, output_size_bytes, output_duration_ms,
                                   expires_at, done_at)
                VALUES (:o, :s, 't', 'f.mp3', 100, 'src/x', 10000,
                        CASE WHEN :s = 'DONE' THEN 'out/x' END,
                        CASE WHEN :s = 'DONE' THEN 100 END,
                        CASE WHEN :s = 'DONE' THEN 10000 END,
                        CASE WHEN :s = 'DONE' THEN now() END,
                        CASE WHEN :s = 'DONE' THEN now() END) RETURNING id
                """).param("o", ownerId).param("s", state).query(UUID.class).single();
    }

    static long job(JdbcClient jdbc, long ownerId, UUID clipId, String state, Instant runAfter) {
        return jdbc.sql("""
                INSERT INTO edit_jobs (owner_id, clip_id, state, run_after)
                VALUES (:o, :c, :s, :r) RETURNING id
                """).param("o", ownerId).param("c", clipId).param("s", state).param("r", java.sql.Timestamp.from(runAfter))
                .query(Long.class).single();
    }
}
