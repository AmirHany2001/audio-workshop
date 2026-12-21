package com.split.editing;

import com.split.clip.Clip;
import com.split.clip.ClipRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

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
    private final ObjectMapper json;
    private final JobFailurePolicy policy;

    JobStateWriter(EditJobRepository jobs, ClipRepository clips, JdbcClient jdbc, Clock clock, ObjectMapper json,
            JobFailurePolicy policy) {
        this.policy = policy;
        this.json = json;
        this.jobs = jobs;
        this.clips = clips;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** What a run needs to know about its clip, read in a short transaction. */
    record JobInput(String sourceKey, List<Operation> ops, boolean sourceIsStandardMp3) {
    }

    /** Null if the clip is gone. The source is a standard MP3 exactly when it is the result of an earlier edit. */
    @Transactional(readOnly = true)
    JobInput inputOf(UUID clipId) {
        return clips.findById(clipId).map(clip -> {
            List<Operation> ops = clip.getOps() == null ? List.of()
                    : json.readValue(clip.getOps(), new TypeReference<List<Operation>>() { });
            boolean standard = clip.getSourceKey() != null && clip.getSourceKey().equals(clip.getOutputKey());
            return new JobInput(clip.getSourceKey(), ops, standard);
        }).orElse(null);
    }

    /** The files a merge joins (in order) and how much they overlap. */
    record MergeInput(boolean mix, List<String> keys, int crossfadeMs, List<Double> gains, List<Integer> startsMs) {
    }

    /** Null when the clip is not the result of a merge (it has no rows in clip_sources). */
    @Transactional(readOnly = true)
    MergeInput mergeInputOf(UUID clipId, Long jobId) {
        record Row(String key, double gain, int start) {
        }
        List<Row> rows = jdbc.sql("""
                SELECT COALESCE(c.output_key, s.object_key), cs.gain, cs.start_offset_ms FROM clip_sources cs
                LEFT JOIN clips c ON c.id = cs.source_clip_id
                LEFT JOIN sound_effects s ON s.id = cs.source_sound_id
                WHERE cs.derived_clip_id = :id ORDER BY cs.position
                """).param("id", clipId).query((rs, i) -> new Row(rs.getString(1), rs.getDouble(2), rs.getInt(3))).list();
        if (rows.isEmpty()) {
            return null;
        }
        var params = jdbc.sql("SELECT COALESCE((params->>'crossfadeMs')::int, 0), COALESCE(params->>'kind', 'merge') = 'mix' FROM edit_jobs WHERE id = :j")
                .param("j", jobId).query((rs, i) -> new Object[] {rs.getInt(1), rs.getBoolean(2)}).single();
        return new MergeInput((Boolean) params[1], rows.stream().map(Row::key).toList(), (Integer) params[0],
                rows.stream().map(Row::gain).toList(), rows.stream().map(Row::start).toList());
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

    /** The source object was deleted after a successful edit: forget its key. */
    @Transactional
    void clearSourceKey(UUID clipId, String deletedKey) {
        clips.findById(clipId).ifPresent(clip -> clip.clearSourceKey(deletedKey));
    }

    /** What {@link #fail} did. */
    enum Outcome {
        /** Another run owns the job now: nothing changed. */
        FENCED,
        /** Put back in the queue, due at {@code runAfter}. */
        RETRY,
        /** Job FAILED and the clip with it (or back to its earlier result). */
        FAILED
    }

    record FailResult(Outcome outcome, Instant runAfter) {
    }

    /**
     * Records a failure: either a retry later (job and clip QUEUED again) or the end (job FAILED, space freed). One
     * transaction, fenced: it only touches a job this run still owns.
     */
    @Transactional
    FailResult fail(JobQueue.ClaimedJob job, String workerId, String code, String message) {
        Instant now = clock.instant();
        String shortMessage = message == null ? code : (message.length() > 500 ? message.substring(0, 500) : message);
        EditJob row = jobs.findById(job.jobId()).orElse(null);
        int maxAttempts = row == null ? job.attempt() : row.getMaxAttempts();
        JobFailurePolicy.Decision decision = policy.decide(code, job.attempt(), maxAttempts);
        if (decision.retry()) {
            Instant runAfter = now.plus(decision.delay());
            if (jobs.requeueOwned(job.jobId(), workerId, job.attempt(), runAfter, shortMessage) != 1) {
                return new FailResult(Outcome.FENCED, null);
            }
            clips.findById(job.clipId()).ifPresent(clip -> clip.setState(com.split.clip.ClipState.QUEUED));
            return new FailResult(Outcome.RETRY, runAfter);
        }
        if (jobs.finishOwned(job.jobId(), workerId, job.attempt(), EditJobState.FAILED.name(), now, shortMessage) != 1) {
            return new FailResult(Outcome.FENCED, null);
        }
        clips.findById(job.clipId()).ifPresent(clip -> {
            if (clip.getOutputKey() != null) {
                clip.restoreAfterFailedReedit(code);   // an earlier result exists: keep it, do not lose it
            } else {
                clip.markFailed(code);
            }
        });
        return new FailResult(Outcome.FAILED, null);
    }

    /** The largest result a clip may have (app_settings.max_output_bytes). */
    long maxOutputBytes() {
        return jdbc.sql("SELECT value FROM app_settings WHERE key = 'max_output_bytes'").query(Long.class).single();
    }

    private long retentionDays() {
        return jdbc.sql("SELECT value FROM app_settings WHERE key = 'retention_days'").query(Long.class).single();
    }
}
