package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.split.support.PostgresTestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The database itself refuses broken rows, whatever code wrote them. */
@SpringBootTest
@Import(PostgresTestConfig.class)
class ClipSchemaTest {

    @Autowired
    JdbcClient jdbc;
    long owner;

    @BeforeEach
    void setUp() {
        ClipTestSupport.clean(jdbc);
        owner = ClipTestSupport.user(jdbc, "schema@example.com", null, null);
    }

    private void insertDone(String outputKey, boolean withExpiry, boolean withDoneAt) {
        jdbc.sql("""
                INSERT INTO clips (owner_id, state, title, original_filename, output_key, expires_at, done_at)
                VALUES (:o, 'DONE', 't', 'f.mp3', :k, CASE WHEN :e THEN now() END, CASE WHEN :d THEN now() END)
                """).param("o", owner).param("k", outputKey).param("e", withExpiry).param("d", withDoneAt).update();
    }

    @Test
    void aDoneClipWithItsOutputIsAccepted() {
        insertDone("out/abc", true, true);

        assertThat(jdbc.sql("SELECT count(*) FROM clips").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void aDoneClipWithoutOutputKeyExpiryOrDoneDateIsRefused() {
        assertThatThrownBy(() -> insertDone(null, true, true)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_done_has_output");
        assertThatThrownBy(() -> insertDone("out/abc", false, true)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertDone("out/abc", true, false)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anUnknownStateIsRefused() {
        assertThatThrownBy(() -> ClipTestSupport.clip(jdbc, owner, "HALF_DONE", 0))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void negativeQuotaAndBadSizesAreRefused() {
        assertThatThrownBy(() -> ClipTestSupport.clip(jdbc, owner, "UPLOADED", -1))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO clips (owner_id, title, original_filename, source_duration_ms)
                VALUES (:o, 't', 'f.mp3', 0)""").param("o", owner).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aClipNeedsAnExistingOwnerAndDeletingTheUserDeletesItsClips() {
        assertThatThrownBy(() -> ClipTestSupport.clip(jdbc, 999_999L, "UPLOADED", 0))
                .isInstanceOf(DataIntegrityViolationException.class);

        ClipTestSupport.clip(jdbc, owner, "UPLOADED", 0);
        jdbc.sql("DELETE FROM users WHERE id = :o").param("o", owner).update();

        assertThat(jdbc.sql("SELECT count(*) FROM clips").query(Integer.class).single()).isZero();
    }
}
