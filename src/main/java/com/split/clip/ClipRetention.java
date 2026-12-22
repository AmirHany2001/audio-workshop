package com.split.clip;

import com.split.config.AppProperties;
import com.split.mail.MailMessage;
import com.split.mail.MailSendException;
import com.split.mail.MailSender;
import com.split.platform.JobRunRecorder;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Finished clips live for a limited time (ADR-008): their owner gets two reminders, then the clip is removed.
 * The rule that protects people: nothing is removed unless the second reminder was really handed to the mail provider,
 * and at least that many days passed since. A broken mail provider therefore keeps files, it never loses them.
 * Every query means "everything that is due", so a run after the host slept does the same as an on-time one.
 */
@Component
class ClipRetention {

    private static final Logger log = LoggerFactory.getLogger(ClipRetention.class);
    private static final int BATCH = 500;
    private static final ZoneId ZONE = ZoneId.of("Africa/Cairo");

    private final JdbcClient jdbc;
    private final OrphanSweeper sweeper;
    private final MailSender mailSender;
    private final MessageSource messages;
    private final Clock clock;
    private final JobRunRecorder recorder;
    private final String link;
    private final boolean enabled;

    ClipRetention(JdbcClient jdbc, OrphanSweeper sweeper, MailSender mailSender, MessageSource messages, Clock clock,
            JobRunRecorder recorder, AppProperties properties,
            @Value("${app.retention.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.sweeper = sweeper;
        this.mailSender = mailSender;
        this.messages = messages;
        this.clock = clock;
        this.recorder = recorder;
        String base = properties.mail().frontendBaseUrl().trim();
        this.link = (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + "/clips";
        this.enabled = enabled;
    }

    /** The first run is soon after a start, because a free host sleeps again after some idle minutes. */
    @Scheduled(initialDelayString = "PT3M", fixedDelayString = "PT6H")
    void scheduled() {
        if (enabled) {
            recorder.run("RETENTION", this::run);
        }
    }

    /** @return a short description of what was done, for job_runs */
    String run() {
        int reminded = remind();
        int removed = removeExpired();
        return "reminders=%d removed=%d".formatted(reminded, removed);
    }

    private record Due(UUID id, String title, Instant expiresAt, boolean second, String email, String language) {
    }

    /** One mail per person, listing every clip that needs a reminder now. */
    private int remind() {
        if (!mailSender.available()) {
            return 0;
        }
        Instant now = clock.instant();
        Duration firstBefore = Duration.ofDays(setting("reminder_first_days"));
        Duration secondBefore = Duration.ofDays(setting("reminder_second_days"));
        List<Due> due = jdbc.sql("""
                SELECT c.id, c.title, c.expires_at, (c.expires_at <= :second) AS second_due, u.email, u.preferred_language
                  FROM clips c JOIN users u ON u.id = c.owner_id
                 WHERE c.state = 'DONE' AND u.status <> 'DELETING'
                   AND ((c.reminder_2d_sent_at IS NULL AND c.expires_at <= :second)
                        OR (c.reminder_7d_sent_at IS NULL AND c.expires_at <= :first))
                 ORDER BY u.id, c.expires_at
                 LIMIT :batch
                """)
                .param("first", Timestamp.from(now.plus(firstBefore)))
                .param("second", Timestamp.from(now.plus(secondBefore)))
                .param("batch", BATCH)
                .query((rs, n) -> new Due(rs.getObject("id", UUID.class), rs.getString("title"),
                        rs.getTimestamp("expires_at").toInstant(), rs.getBoolean("second_due"), rs.getString("email"),
                        rs.getString("preferred_language")))
                .list();
        Map<String, List<Due>> byPerson = new LinkedHashMap<>();
        due.forEach(d -> byPerson.computeIfAbsent(d.email(), k -> new ArrayList<>()).add(d));

        int sent = 0;
        for (List<Due> clips : byPerson.values()) {
            // A second reminder that is late still leaves the promised days: the date moves, and the mail says so.
            Instant earliest = now.plus(secondBefore);
            try {
                mailSender.send(mail(clips, earliest));
            } catch (MailSendException e) {
                log.warn("deletion_reminder_not_sent reason={}", e.getMessage());   // the next run tries again
                continue;
            }
            clips.forEach(d -> markReminded(d, now, earliest));
            sent++;
        }
        return sent;
    }

    private MailMessage mail(List<Due> clips, Instant earliest) {
        Locale locale = Locale.forLanguageTag(clips.getFirst().language());
        DateTimeFormatter date = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale).withZone(ZONE);
        StringBuilder lines = new StringBuilder();
        for (Due d : clips) {
            Instant goes = d.second() && d.expiresAt().isBefore(earliest) ? earliest : d.expiresAt();
            lines.append("- ").append(d.title()).append(": ").append(date.format(goes)).append('\n');
        }
        return new MailMessage(clips.getFirst().email(), messages.getMessage("mail.deletion.subject", null, locale),
                messages.getMessage("mail.deletion.body", new Object[] {lines.toString(), link}, locale));
    }

    /** Guarded by the old date: a clip edited while the mail was leaving starts its new life unmarked. */
    private void markReminded(Due d, Instant now, Instant earliest) {
        Instant expires = d.second() && d.expiresAt().isBefore(earliest) ? earliest : d.expiresAt();
        jdbc.sql("""
                UPDATE clips SET reminder_7d_sent_at = COALESCE(reminder_7d_sent_at, :now),
                                 reminder_2d_sent_at = CASE WHEN :second THEN :now ELSE reminder_2d_sent_at END,
                                 expires_at = :expires, version = version + 1
                 WHERE id = :id AND state = 'DONE' AND expires_at = :old
                """)
                .param("now", Timestamp.from(now)).param("second", d.second()).param("expires", Timestamp.from(expires))
                .param("id", d.id()).param("old", Timestamp.from(d.expiresAt())).update();
    }

    private int removeExpired() {
        Timestamp now = Timestamp.from(clock.instant());
        List<UUID> ids = jdbc.sql("""
                SELECT id FROM clips
                 WHERE state = 'DONE' AND expires_at <= :now AND reminder_2d_sent_at IS NOT NULL
                 ORDER BY expires_at LIMIT :batch
                """).param("now", now).param("batch", BATCH).query(UUID.class).list();
        int removed = 0;
        for (UUID id : ids) {
            try {
                // One statement: an edit, or a merge or mix that uses the clip, started a moment ago keeps it.
                int claimed = jdbc.sql("""
                        UPDATE clips c SET state = 'DELETED', quota_bytes = 0, version = c.version + 1
                         WHERE c.id = :id AND c.state = 'DONE' AND c.expires_at <= :now
                           AND c.reminder_2d_sent_at IS NOT NULL
                           AND NOT EXISTS (SELECT 1 FROM clip_sources s JOIN edit_jobs j ON j.clip_id = s.derived_clip_id
                                            WHERE s.source_clip_id = c.id AND j.state IN ('QUEUED', 'PROCESSING'))
                        """).param("id", id).param("now", now).update();
                if (claimed == 1 && sweeper.purge(id)) {
                    removed++;
                }
            } catch (RuntimeException e) {
                log.warn("retention_item_failed clipId={}", id, e);   // the sweep or the next run finishes it
            }
        }
        return removed;
    }

    private long setting(String key) {
        return jdbc.sql("SELECT value FROM app_settings WHERE key = :k").param("k", key).query(Long.class).single();
    }
}
