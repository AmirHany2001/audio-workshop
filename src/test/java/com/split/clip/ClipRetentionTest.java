package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.mail.MailSendException;
import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import com.split.support.RecordingMailConfig;
import com.split.support.RecordingMailSender;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import({PostgresTestConfig.class, RecordingMailConfig.class})
class ClipRetentionTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    ClipRetention retention;
    @Autowired
    RecordingMailSender mail;
    @Autowired
    StorageService storage;

    private long owner;

    @BeforeEach
    void setUp() {
        mail.reset();
        jdbc.sql("DELETE FROM edit_jobs").update();
        jdbc.sql("DELETE FROM clips").update();
        jdbc.sql("DELETE FROM mail_outbox").update();
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        owner = jdbc.sql("""
                INSERT INTO users (email, password_hash, email_verified_at, preferred_language)
                VALUES ('keep@example.com', 'x', now(), 'en') RETURNING id
                """).query(Long.class).single();
    }

    /** A finished clip that expires {@code hours} from now (negative: in the past), with a stored result. */
    private UUID clip(String title, int hours) throws Exception {
        UUID id = UUID.randomUUID();
        Path f = Files.createTempFile("rt", ".bin");
        Files.writeString(f, "bytes");
        storage.put("out/" + id, f, "audio/mpeg");
        jdbc.sql("""
                INSERT INTO clips (id, owner_id, state, title, original_filename, quota_bytes, output_key,
                                   output_size_bytes, output_duration_ms, expires_at, done_at)
                VALUES (:id, :o, 'DONE', :t, 'f.mp3', 100, :k, 100, 10000, now() + make_interval(hours => :h), now())
                """).param("id", id).param("o", owner).param("t", title).param("k", "out/" + id).param("h", hours)
                .update();
        return id;
    }

    private int count(String where, UUID id) {
        return jdbc.sql("SELECT count(*) FROM clips WHERE id = :id AND " + where).param("id", id)
                .query(Integer.class).single();
    }

    @Test
    void oneMailListsEveryClipThatIsDueAndIsNotRepeated() throws Exception {
        UUID soon = clip("Six days left", 6 * 24);
        clip("Five days left", 5 * 24);
        clip("Far away", 20 * 24);

        retention.run();
        retention.run();

        assertThat(mail.sent()).hasSize(1);
        assertThat(mail.sent().getFirst().text()).contains("Six days left", "Five days left", "/clips")
                .doesNotContain("Far away");
        assertThat(count("reminder_7d_sent_at IS NOT NULL AND reminder_2d_sent_at IS NULL", soon)).isOne();
    }

    @Test
    void theSecondReminderComesSeparately() throws Exception {
        UUID id = clip("a", 6 * 24);
        retention.run();
        jdbc.sql("UPDATE clips SET expires_at = now() + interval '40 hours' WHERE id = :id").param("id", id).update();

        retention.run();

        assertThat(mail.sent()).hasSize(2);
        assertThat(count("reminder_2d_sent_at IS NOT NULL", id)).isOne();
    }

    @Test
    void anOverdueClipIsNotRemovedBeforeItsPersonWasWarnedTwoDaysAhead() throws Exception {
        UUID id = clip("late", -100);

        retention.run();

        assertThat(mail.sent()).hasSize(1);
        assertThat(count("state = 'DONE' AND expires_at > now() + interval '47 hours'", id)).isOne();
    }

    @Test
    void aClipIsRemovedWithItsFileAfterTheWarnedDateOnly() throws Exception {
        UUID id = clip("old", -1);
        jdbc.sql("UPDATE clips SET reminder_7d_sent_at = now(), reminder_2d_sent_at = now() WHERE id = :id")
                .param("id", id).update();

        retention.run();

        assertThat(count("true", id)).isZero();
        assertThat(Files.exists(Path.of("target/test-storage", "out", id.toString()))).isFalse();
    }

    @Test
    void aFailingMailProviderKeepsEverything() throws Exception {
        UUID id = clip("keep", -100);
        mail.failWith(new MailSendException("down", true, null));

        retention.run();

        assertThat(count("state = 'DONE' AND reminder_2d_sent_at IS NULL", id)).isOne();
    }

    @Test
    void aClipThatAWaitingMergeUsesStays() throws Exception {
        UUID input = clip("input", -1);
        UUID derived = clip("derived", 20 * 24);
        jdbc.sql("UPDATE clips SET reminder_7d_sent_at = now(), reminder_2d_sent_at = now() WHERE id = :id")
                .param("id", input).update();
        jdbc.sql("INSERT INTO clip_sources (derived_clip_id, position, source_clip_id) VALUES (:d, 0, :s)")
                .param("d", derived).param("s", input).update();
        jdbc.sql("INSERT INTO edit_jobs (clip_id, owner_id) VALUES (:d, :o)")
                .param("d", derived).param("o", owner).update();

        retention.run();

        assertThat(count("state = 'DONE'", input)).isOne();
    }
}
