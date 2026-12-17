package com.split.editing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.split.platform.JobRunRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Finds jobs whose run was lost (the app was killed, or the host slept, while the job was PROCESSING) and treats the
 * lost run like a failure: back to the queue while it has attempts left, FAILED after that. Counting the lost run as an
 * attempt is deliberate: a job that kills the application every time ends FAILED instead of looping forever.
 * Every candidate is handled in its own transaction and is fenced by its lock holder and attempt number, so a run that
 * was only slow cannot overwrite what recovery decided.
 */
@Component
public class StuckJobRecovery {

    private static final Logger log = LoggerFactory.getLogger(StuckJobRecovery.class);
    private static final int BATCH = 100;

    private record Candidate(long jobId, UUID clipId, long ownerId, String lockedBy, int attempts) {
    }

    private final JdbcClient jdbc;
    private final JobStateWriter writer;
    private final WorkerIdentity worker;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final JobRunRecorder recorder;
    private final Duration stuckAfter;
    private final boolean enabled;

    StuckJobRecovery(JdbcClient jdbc, JobStateWriter writer, WorkerIdentity worker, Clock clock,
            ApplicationEventPublisher events, JobRunRecorder recorder,
            @Value("${app.jobs.stuck-after:PT15M}") String stuckAfter,
            @Value("${app.sweep.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.writer = writer;
        this.worker = worker;
        this.clock = clock;
        this.events = events;
        this.recorder = recorder;
        this.stuckAfter = Duration.parse(stuckAfter);
        this.enabled = enabled;
    }

    /** At startup nothing of ours is running, so a job locked by any other boot id is certainly lost. */
    @EventListener(ApplicationReadyEvent.class)
    void atStartup() {
        if (enabled) {
            recorder.run("STUCK_JOBS_STARTUP", this::recoverAfterRestart);
        }
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT5M")
    void periodic() {
        if (enabled) {
            recorder.run("STUCK_JOBS", this::recoverStale);
        }
    }

    /** @return a short description for job_runs */
    String recoverAfterRestart() {
        List<Candidate> lost = jdbc.sql("""
                SELECT id, clip_id, owner_id, locked_by, attempts FROM edit_jobs
                WHERE state = 'PROCESSING' AND runner = 'APP' AND type = 'EDIT' AND locked_by IS DISTINCT FROM :me
                ORDER BY id LIMIT :batch
                """).param("me", worker.id()).param("batch", BATCH).query(this::candidate).list();
        return "recovered=" + handle(lost);
    }

    /** Jobs that have been PROCESSING for longer than the limit (the FFmpeg time limit plus a margin). */
    String recoverStale() {
        Instant cutoff = clock.instant().minus(stuckAfter);
        List<Candidate> lost = jdbc.sql("""
                SELECT id, clip_id, owner_id, locked_by, attempts FROM edit_jobs
                WHERE state = 'PROCESSING' AND runner = 'APP' AND type = 'EDIT' AND locked_at < :cutoff
                ORDER BY id LIMIT :batch
                """).param("cutoff", java.sql.Timestamp.from(cutoff)).param("batch", BATCH).query(this::candidate).list();
        return "recovered=" + handle(lost);
    }

    private Candidate candidate(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Candidate(rs.getLong("id"), rs.getObject("clip_id", UUID.class), rs.getLong("owner_id"),
                rs.getString("locked_by"), rs.getInt("attempts"));
    }

    private int handle(List<Candidate> lost) {
        int changed = 0;
        for (Candidate c : lost) {
            try {
                var claimed = new JobQueue.ClaimedJob(c.jobId(), c.clipId(), c.ownerId(), c.attempts());
                var result = writer.fail(claimed, c.lockedBy(), "JOB_LOST", "The run was lost (restart or no progress)");
                if (result.outcome() != JobStateWriter.Outcome.FENCED) {
                    changed++;
                    log.warn("job_recovered jobId={} outcome={} attempt={}", c.jobId(), result.outcome(), c.attempts());
                    if (result.outcome() == JobStateWriter.Outcome.RETRY) {
                        events.publishEvent(new JobRescheduled(result.runAfter()));
                    }
                }
            } catch (RuntimeException e) {
                log.error("job_recovery_failed jobId={}", c.jobId(), e);   // the next run tries again
            }
        }
        return changed;
    }
}
