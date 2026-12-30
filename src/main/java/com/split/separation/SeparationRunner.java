package com.split.separation;

import com.split.storage.StorageService;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Moves separations along: QUEUED ones are sent to the worker, RUNNING ones are asked about. No thread waits for the
 * model, and no transaction is open while the worker or the storage is called.
 *
 * <p>The database is only read while something is in progress: a free database sleeps when nobody touches it, and a
 * query every few seconds would keep it awake for nothing. After a restart the first tick looks once.
 */
@Component
class SeparationRunner {

    private static final Logger log = LoggerFactory.getLogger(SeparationRunner.class);
    /** The longer of the worker's two attempts plus waiting for a container. */
    private static final Duration RUN_LIMIT = Duration.ofMinutes(45);
    private static final Duration SUBMIT_LIMIT = Duration.ofMinutes(10);
    private static final Duration URL_VALIDITY = Duration.ofHours(2);
    private static final Duration RESULT_TTL = Duration.ofHours(24);
    private static final String MP3 = "audio/mpeg";

    private final JdbcClient jdbc;
    private final SeparationWorker worker;
    private final StorageService storage;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final boolean auto;
    private final AtomicBoolean somethingToDo = new AtomicBoolean(true);

    SeparationRunner(JdbcClient jdbc, SeparationWorker worker, StorageService storage, TransactionTemplate transaction,
            Clock clock, @Value("${app.separation.auto-poll:true}") boolean auto) {
        this.jdbc = jdbc;
        this.worker = worker;
        this.storage = storage;
        this.transaction = transaction;
        this.clock = clock;
        this.auto = auto;
    }

    @TransactionalEventListener
    void onQueued(SeparationQueued event) {
        somethingToDo.set(true);
    }

    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "${app.separation.poll-interval:PT10S}")
    void tick() {
        if (auto && worker.isConfigured() && somethingToDo.getAndSet(false)) {
            try {
                advance();
            } catch (RuntimeException e) {
                somethingToDo.set(true);
                log.warn("separation_tick_failed", e);
            }
        }
    }

    private record Active(UUID id, SeparationMode mode, String state, String jobId, String audioKey, Instant created,
            Instant started) {
    }

    /** One step for every separation in progress. */
    void advance() {
        List<Active> active = jdbc.sql("""
                SELECT s.id, s.mode, s.state, s.worker_job_id, c.output_key, s.created_at, s.started_at
                FROM separations s LEFT JOIN clips c ON c.id = s.clip_id
                WHERE s.state IN ('QUEUED','RUNNING') ORDER BY s.created_at LIMIT 20
                """).query((rs, n) -> new Active(rs.getObject(1, UUID.class), SeparationMode.valueOf(rs.getString(2)),
                        rs.getString(3), rs.getString(4), rs.getString(5), rs.getTimestamp(6).toInstant(),
                        rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant()))
                .list();
        for (Active one : active) {
            somethingToDo.set(true);   // look again next time; the tick after the last one finds nothing and stops
            if (one.state().equals("QUEUED")) {
                submit(one);
            } else {
                ask(one);
            }
        }
    }

    private void submit(Active one) {
        if (one.audioKey() == null) {
            fail(one.id(), "BAD_INPUT");   // the clip was deleted before the job started
            return;
        }
        try {
            Map<String, URI> outputs = new LinkedHashMap<>();
            for (String stem : one.mode().stems()) {
                outputs.put(stem, storage.presignUpload(SeparationMode.storageKey(one.id(), stem), MP3, URL_VALIDITY));
            }
            String jobId = worker.submit(one.mode(), storage.presignDownload(one.audioKey(), URL_VALIDITY), outputs);
            jdbc.sql("""
                    UPDATE separations SET state = 'RUNNING', worker_job_id = :job, started_at = :now
                    WHERE id = :id AND state = 'QUEUED'
                    """).param("job", jobId).param("now", Timestamp.from(clock.instant())).param("id", one.id()).update();
        } catch (SeparationWorker.WorkerException e) {
            log.warn("separation_submit_failed id={} reason={}", one.id(), e.getMessage());
            if (one.created().isBefore(clock.instant().minus(SUBMIT_LIMIT))) {
                fail(one.id(), "WORKER_UNAVAILABLE");
            }
        }
    }

    private void ask(Active one) {
        boolean overdue = one.started().isBefore(clock.instant().minus(RUN_LIMIT));
        SeparationWorker.Progress progress;
        try {
            progress = worker.poll(one.jobId());
        } catch (SeparationWorker.WorkerException e) {
            log.warn("separation_poll_failed id={} reason={}", one.id(), e.getMessage());
            if (overdue) {
                fail(one.id(), "TIMEOUT");
            }
            return;
        }
        switch (progress.status()) {
            case "DONE" -> finish(one, progress.stems());
            case "FAILED" -> fail(one.id(), progress.error() == null ? "WORKER_FAILED" : progress.error());
            default -> {
                if (overdue) {
                    fail(one.id(), "TIMEOUT");
                }
            }
        }
    }

    private void finish(Active one, Map<String, SeparationWorker.Stem> stems) {
        for (String name : one.mode().stems()) {
            SeparationWorker.Stem stem = stems.get(name);
            if (stem == null || stem.bytes() <= 0 || stem.durationMs() <= 0
                    || !storage.exists(SeparationMode.storageKey(one.id(), name))) {
                log.warn("separation_result_incomplete id={} stem={}", one.id(), name);
                fail(one.id(), "WORKER_FAILED");
                return;
            }
        }
        Instant now = clock.instant();
        transaction.executeWithoutResult(status -> {
            int changed = jdbc.sql("""
                    UPDATE separations SET state = 'DONE', finished_at = :now, expires_at = :until
                    WHERE id = :id AND state = 'RUNNING'
                    """).param("now", Timestamp.from(now)).param("until", Timestamp.from(now.plus(RESULT_TTL)))
                    .param("id", one.id()).update();
            if (changed != 1) {
                return;
            }
            for (String name : one.mode().stems()) {
                jdbc.sql("""
                        INSERT INTO separation_outputs (separation_id, stem, storage_key, size_bytes, duration_ms)
                        VALUES (:id, :stem, :key, :size, :ms)
                        """).param("id", one.id()).param("stem", name)
                        .param("key", SeparationMode.storageKey(one.id(), name))
                        .param("size", stems.get(name).bytes()).param("ms", stems.get(name).durationMs()).update();
            }
        });
    }

    private void fail(UUID id, String code) {
        jdbc.sql("""
                UPDATE separations SET state = 'FAILED', error_code = :code, finished_at = :now
                WHERE id = :id AND state IN ('QUEUED','RUNNING')
                """).param("code", code.length() > 40 ? code.substring(0, 40) : code)
                .param("now", Timestamp.from(clock.instant())).param("id", id).update();
    }
}
