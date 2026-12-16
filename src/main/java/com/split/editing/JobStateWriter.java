package com.split.editing;

import com.split.clip.Clip;
import com.split.clip.ClipRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The short database steps at the end of a job. Their own bean so each is a real transaction, and so the handler that
 * runs the engine never holds one. Both steps are FENCED: they only change a job this very run still owns
 * (same id, still PROCESSING, same locked_by and attempt number). If recovery gave the job to someone else meanwhile,
 * they change nothing and return false.
 */
@Service
class JobStateWriter {

    private final EditJobRepository jobs;
    private final ClipRepository clips;
    private final JdbcClient jdbc;
    private final Clock clock;

    JobStateWriter(EditJobRepository jobs, ClipRepository clips, JdbcClient jdbc, Clock clock) {
        this.jobs = jobs;
        this.clips = clips;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Where the source is, read in a short transaction. Empty if the clip is gone. */
    @Transactional(readOnly = true)
    String sourceKeyOf(UUID clipId) {
        return clips.findById(clipId).map(Clip::getSourceKey).orElse(null);
    }

    /** Job DONE and clip DONE together. False = fenced out: nothing changed. */
    @Transactional
    boolean complete(JobQueue.ClaimedJob job, String workerId, String outputKey, long sizeBytes, int durationMs) {
        Instant now = clock.instant();
        if (jobs.finishOwned(job.jobId(), workerId, job.attempt(), EditJobState.DONE.name(), now, null) != 1) {
            return false;
        }
        Clip clip = clips.findById(job.clipId()).orElseThrow();
        clip.markDone(outputKey, sizeBytes, durationMs, now, now.plus(Duration.ofDays(retentionDays())));
        return true;
    }

    /** Job FAILED and clip FAILED together (the space is freed). False = fenced out. */
    @Transactional
    boolean fail(JobQueue.ClaimedJob job, String workerId, String code, String message) {
        Instant now = clock.instant();
        String shortMessage = message == null ? code : (message.length() > 500 ? message.substring(0, 500) : message);
        if (jobs.finishOwned(job.jobId(), workerId, job.attempt(), EditJobState.FAILED.name(), now, shortMessage) != 1) {
            return false;
        }
        clips.findById(job.clipId()).ifPresent(clip -> clip.markFailed(code));
        return true;
    }

    /** The largest result a clip may have (app_settings.max_output_bytes). */
    long maxOutputBytes() {
        return jdbc.sql("SELECT value FROM app_settings WHERE key = 'max_output_bytes'").query(Long.class).single();
    }

    private long retentionDays() {
        return jdbc.sql("SELECT value FROM app_settings WHERE key = 'retention_days'").query(Long.class).single();
    }
}
