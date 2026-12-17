package com.split.clip;

import com.split.platform.JobRunRecorder;
import com.split.storage.StorageService;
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
 * Removes clips nobody will use any more, and their files, so the quota and the bucket do not fill with leftovers.
 * Every query means "everything that is due", never "since the last run", so a late run (the host slept) gives the same
 * result as an on-time one.
 *
 * <p>Order matters. A clip is first moved to DELETED by an UPDATE guarded by its expected state: if the user started an
 * edit in the same moment, the state already changed, the UPDATE matches nothing and the clip is left alone. Only then
 * are the files deleted, and only then the row. If deleting a file fails, the row stays DELETED and the next run
 * finishes it. No transaction spans the storage calls.
 */
@Component
class OrphanSweeper {

    private static final Logger log = LoggerFactory.getLogger(OrphanSweeper.class);
    private static final int BATCH = 100;

    private final JdbcClient jdbc;
    private final StorageService storage;
    private final Clock clock;
    private final JobRunRecorder recorder;
    private final Duration pendingAge;
    private final Duration uploadedAge;
    private final Duration failedAge;
    private final boolean enabled;

    OrphanSweeper(JdbcClient jdbc, StorageService storage, Clock clock, JobRunRecorder recorder,
            @Value("${app.sweep.pending-upload-age:PT2H}") String pendingAge,
            @Value("${app.sweep.uploaded-age:PT24H}") String uploadedAge,
            @Value("${app.sweep.failed-age:P7D}") String failedAge,
            @Value("${app.sweep.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.clock = clock;
        this.recorder = recorder;
        this.pendingAge = Duration.parse(pendingAge);
        this.uploadedAge = Duration.parse(uploadedAge);
        this.failedAge = Duration.parse(failedAge);
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    void atStartup() {
        if (enabled) {
            recorder.run("ORPHAN_SWEEP", this::sweep);
        }
    }

    @Scheduled(initialDelayString = "PT15M", fixedDelayString = "PT15M")
    void periodic() {
        if (enabled) {
            recorder.run("ORPHAN_SWEEP", this::sweep);
        }
    }

    /** @return a short description of what was removed, for job_runs */
    String sweep() {
        int pending = expire("PENDING_UPLOAD", pendingAge, false);
        int uploaded = expire("UPLOADED", uploadedAge, false);
        int failed = expire("FAILED", failedAge, true);
        int deleted = finishDeleted();
        int sources = clearLeftoverSources();
        return "pending=%d uploaded=%d failed=%d deleted=%d sources=%d".formatted(pending, uploaded, failed, deleted, sources);
    }

    /** Clips in {@code state} that are older than {@code age}: mark DELETED (guarded), then remove files and row. */
    private int expire(String state, Duration age, boolean sinceLastJob) {
        Timestamp cutoff = Timestamp.from(clock.instant().minus(age));
        // A failed clip is as old as its last job: a user who retried yesterday must not lose it today.
        String since = sinceLastJob
                ? "COALESCE((SELECT max(j.finished_at) FROM edit_jobs j WHERE j.clip_id = c.id), c.created_at)"
                : "c.created_at";
        List<UUID> ids = jdbc.sql("SELECT c.id FROM clips c WHERE c.state = :s AND " + since + " < :cutoff "
                        + "ORDER BY c.created_at LIMIT :batch")
                .param("s", state).param("cutoff", cutoff).param("batch", BATCH).query(UUID.class).list();
        int removed = 0;
        for (UUID id : ids) {
            try {
                int claimed = jdbc.sql("""
                        UPDATE clips SET state = 'DELETED', quota_bytes = 0, version = version + 1
                        WHERE id = :id AND state = :s
                        """).param("id", id).param("s", state).update();
                if (claimed == 1 && purge(id)) {
                    removed++;
                }
            } catch (RuntimeException e) {
                log.warn("sweep_item_failed clipId={}", id, e);   // the next run continues
            }
        }
        return removed;
    }

    /** Rows already DELETED (a delete or a sweep that was cut short): finish them. */
    private int finishDeleted() {
        List<UUID> ids = jdbc.sql("SELECT id FROM clips WHERE state = 'DELETED' ORDER BY created_at LIMIT :batch")
                .param("batch", BATCH).query(UUID.class).list();
        int removed = 0;
        for (UUID id : ids) {
            try {
                if (purge(id)) {
                    removed++;
                }
            } catch (RuntimeException e) {
                log.warn("sweep_item_failed clipId={}", id, e);
            }
        }
        return removed;
    }

    /** DONE clips whose source object was not deleted after the edit: delete it now and forget the key. */
    private int clearLeftoverSources() {
        record Leftover(UUID id, String key) {
        }
        List<Leftover> rows = jdbc.sql("""
                SELECT id, source_key FROM clips
                WHERE state = 'DONE' AND source_key IS NOT NULL AND source_key IS DISTINCT FROM output_key
                ORDER BY created_at LIMIT :batch
                """).param("batch", BATCH).query((rs, n) -> new Leftover(rs.getObject(1, UUID.class), rs.getString(2))).list();
        int cleared = 0;
        for (Leftover row : rows) {
            try {
                storage.delete(row.key());
                cleared += jdbc.sql("""
                        UPDATE clips SET source_key = NULL, version = version + 1
                        WHERE id = :id AND state = 'DONE' AND source_key = :k
                        """).param("id", row.id()).param("k", row.key()).update();
            } catch (RuntimeException e) {
                log.warn("sweep_source_failed clipId={}", row.id(), e);
            }
        }
        return cleared;
    }

    /** Files first (a missing file is fine), then the row. False if the row was not DELETED any more. */
    private boolean purge(UUID id) {
        var keys = jdbc.sql("SELECT source_key, output_key FROM clips WHERE id = :id AND state = 'DELETED'")
                .param("id", id).query((rs, n) -> new String[] {rs.getString(1), rs.getString(2)}).optional();
        if (keys.isEmpty()) {
            return false;
        }
        for (String key : keys.get()) {
            if (key != null) {
                storage.delete(key);
            }
        }
        // An upload that stopped after the file was stored but before the clip learned its key.
        storage.delete("src/" + id);
        return jdbc.sql("DELETE FROM clips WHERE id = :id AND state = 'DELETED'").param("id", id).update() == 1;
    }
}
