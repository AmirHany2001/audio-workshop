package com.split.separation;

import com.split.platform.JobRunRecorder;
import com.split.storage.StorageService;
import com.split.user.AccountDataEraser;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Removes results nobody saved, 24 hours after they were made, and everything of a deleted account. A row younger
 * than 24 hours stays even when it failed, because it counts towards the daily limit.
 */
@Component
class SeparationCleanup implements AccountDataEraser {

    private static final Logger log = LoggerFactory.getLogger(SeparationCleanup.class);
    private static final Duration KEEP = Duration.ofHours(24);

    private final JdbcClient jdbc;
    private final StorageService storage;
    private final Clock clock;
    private final JobRunRecorder recorder;
    private final boolean enabled;

    SeparationCleanup(JdbcClient jdbc, StorageService storage, Clock clock, JobRunRecorder recorder,
            @Value("${app.sweep.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.clock = clock;
        this.recorder = recorder;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    void atStartup() {
        periodic();
    }

    @Scheduled(initialDelayString = "PT1H", fixedDelayString = "PT1H")
    void periodic() {
        if (enabled) {
            recorder.run("SEPARATION_CLEANUP", this::sweep);
        }
    }

    String sweep() {
        Timestamp now = Timestamp.from(clock.instant());
        // claim first: a save that runs at the same moment either wins (it holds the row lock) or finds it EXPIRED
        jdbc.sql("""
                UPDATE separations SET state = 'EXPIRED'
                WHERE created_at < :old AND (state = 'FAILED' OR (state = 'DONE' AND expires_at <= :now))
                """).param("old", Timestamp.from(clock.instant().minus(KEEP))).param("now", now).update();
        List<UUID> expired = jdbc.sql("SELECT id FROM separations WHERE state = 'EXPIRED' LIMIT 100")
                .query(UUID.class).list();
        int removed = 0;
        for (UUID id : expired) {
            try {
                deleteUnsavedFiles(id);
                removed += jdbc.sql("DELETE FROM separations WHERE id = :id").param("id", id).update();
            } catch (RuntimeException e) {
                log.warn("separation_cleanup_failed id={}", id, e);   // stays EXPIRED, the next run retries
            }
        }
        return "removed=" + removed;
    }

    /** Every file a separation may have written, also half a result, except those that became clips. */
    private void deleteUnsavedFiles(UUID id) {
        List<String> saved = jdbc.sql("""
                SELECT stem FROM separation_outputs WHERE separation_id = :id AND saved_at IS NOT NULL
                """).param("id", id).query(String.class).list();
        for (SeparationMode mode : SeparationMode.values()) {
            for (String stem : mode.stems()) {
                if (!saved.contains(stem)) {
                    storage.delete(SeparationMode.storageKey(id, stem));
                }
            }
        }
    }

    @Override
    public void erase(long userId) {
        // saved stems belong to clips, and the clip feature erases those
        jdbc.sql("SELECT id FROM separations WHERE owner_id = :o").param("o", userId).query(UUID.class).list()
                .forEach(this::deleteUnsavedFiles);
    }
}
