package com.split.clip;

import org.springframework.jdbc.core.simple.JdbcClient;

/** Inserts users and clips straight with SQL, so a test does not depend on the code it is testing. */
final class ClipTestSupport {

    private ClipTestSupport() {
    }

    static void clean(JdbcClient jdbc) {
        jdbc.sql("DELETE FROM clips").update();
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("UPDATE app_settings SET value = '10' WHERE key = 'max_clips_per_user'").update();
        jdbc.sql("UPDATE app_settings SET value = '104857600' WHERE key = 'max_bytes_per_user'").update();
        jdbc.sql("UPDATE app_settings SET value = '31457280' WHERE key = 'max_output_bytes'").update();
    }

    static long user(JdbcClient jdbc, String email, Integer clipsOverride, Long bytesOverride) {
        return jdbc.sql("""
                INSERT INTO users (email, password_hash, email_verified_at, max_clips_override, max_bytes_override)
                VALUES (:e, 'x', now(), :c, :b) RETURNING id
                """).param("e", email).param("c", clipsOverride).param("b", bytesOverride)
                .query(Long.class).single();
    }

    static void clip(JdbcClient jdbc, long ownerId, String state, long quotaBytes) {
        jdbc.sql("""
                INSERT INTO clips (owner_id, state, title, original_filename, quota_bytes,
                                   output_key, expires_at, done_at)
                VALUES (:o, :s, 't', 'f.mp3', :q,
                        CASE WHEN :s = 'DONE' THEN 'out/k' END,
                        CASE WHEN :s = 'DONE' THEN now() END,
                        CASE WHEN :s = 'DONE' THEN now() END)
                """).param("o", ownerId).param("s", state).param("q", quotaBytes).update();
    }

    static void setting(JdbcClient jdbc, String key, String value) {
        jdbc.sql("UPDATE app_settings SET value = :v WHERE key = :k").param("v", value).param("k", key).update();
    }
}
