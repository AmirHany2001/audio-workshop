package com.split.editing;

import com.split.clip.Clip;
import com.split.clip.ClipErrorCode;
import com.split.clip.ClipRepository;
import com.split.clip.ClipState;
import com.split.clip.QuotaService;
import com.split.platform.ApiException;
import com.split.user.User;
import com.split.user.UserRepository;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The queue, kept in PostgreSQL: {@link #enqueue} adds a job and {@link #claim} takes one. Each is one short
 * transaction, so the job and its clip always change together (a clip is QUEUED if and only if a job is waiting).
 * Running the job happens elsewhere and never inside these transactions.
 */
@Service
public class JobQueue {

    /** What a worker gets back: enough to find its work, not the entity. */
    public record ClaimedJob(Long jobId, UUID clipId, Long ownerId, int attempt) {
    }

    private final EditJobRepository jobs;
    private final ClipRepository clips;
    private final UserRepository users;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final OperationValidator validator;
    private final QuotaService quota;
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    JobQueue(EditJobRepository jobs, ClipRepository clips, UserRepository users, Clock clock,
            ApplicationEventPublisher events, OperationValidator validator, QuotaService quota, JdbcClient jdbc,
            ObjectMapper json) {
        this.validator = validator;
        this.quota = quota;
        this.jdbc = jdbc;
        this.json = json;
        this.jobs = jobs;
        this.clips = clips;
        this.users = users;
        this.clock = clock;
        this.events = events;
    }

    /** Convert only: no operations. */
    @Transactional
    public Long enqueue(Long ownerId, UUID clipId) {
        return enqueue(ownerId, clipId, List.of());
    }

    /**
     * Queues the conversion of a file that just arrived into a finished MP3 clip. No rules of an edit apply (a file
     * shorter than the shortest edit result is still the person's file), and the room was reserved by the upload.
     * Joins the upload's transaction.
     */
    @Transactional
    public void prepare(Long ownerId, UUID clipId) {
        Clip clip = clips.findOwned(clipId, ownerId).orElseThrow(() -> new ApiException(ClipErrorCode.CLIP_NOT_FOUND));
        clip.setOps("[]");
        clip.setState(ClipState.QUEUED);
        clips.saveAndFlush(clip);
        EditJob job = jobs.saveAndFlush(EditJob.forClip(users.getReferenceById(ownerId), clip, clock.instant()));
        events.publishEvent(new JobQueued(job.getId()));
    }

    /**
     * Puts the clip's edit in the queue. The clip must be the caller's and UPLOADED (first edit) or DONE (editing a
     * result again). The operations are checked against the clip's current length first. A second submit, even at the
     * same instant, is refused: the clip's version check stops a concurrent change, and the database's unique index is
     * the last line of defence.
     */
    @Transactional
    public Long enqueue(Long ownerId, UUID clipId, List<Operation> ops) {
        Clip clip = clips.findOwned(clipId, ownerId).orElseThrow(() -> new ApiException(ClipErrorCode.CLIP_NOT_FOUND));
        ClipState from = clip.getState();
        boolean retry = from == ClipState.FAILED;
        if (from != ClipState.UPLOADED && from != ClipState.DONE && !(retry && clip.getSourceKey() != null)) {
            throw new ApiException(ClipErrorCode.CLIP_NOT_READY);   // FAILED clips whose source is gone cannot retry
        }
        if (clips.isInputOfActiveMerge(clipId)) {
            throw new ApiException(ClipErrorCode.CLIP_BUSY);   // a merge is about to read this clip's file
        }
        boolean again = from == ClipState.DONE;
        Integer length = again ? clip.getOutputDurationMs() : clip.getSourceDurationMs();
        long resultMs = validator.validate(ops, length);
        // The element type must be given: a List<Operation> loses its type at run time, and without it Jackson would
        // leave out the "type" field the reader needs.
        String opsJson = json.writerFor(new TypeReference<List<Operation>>() { }).writeValueAsString(ops);
        User owner = users.getReferenceById(ownerId);
        try {
            if (again) {
                // The old result stays until the new one exists, so room for both is reserved now.
                long room = Math.min(maxOutputBytes(), Math.max(resultMs, 0) / 1000 * 24_000 + 256 * 1024);
                quota.ensureRoomFor(ownerId, room);
                clip.beginReedit(opsJson, clip.getOutputSizeBytes() + room);
            } else if (retry) {
                // A failed clip counts 0 in the quota, so its room must be checked again like a new upload.
                long room = Math.min(maxOutputBytes(), Math.max(resultMs, 0) / 1000 * 24_000 + 256 * 1024);
                quota.ensureRoomFor(ownerId, room);
                clip.beginRetry(opsJson, room);
            } else {
                clip.setOps(opsJson);
            }
            clip.setState(ClipState.QUEUED);
            clips.saveAndFlush(clip);   // version check: a concurrent delete or enqueue of this clip fails here
            EditJob job = jobs.saveAndFlush(EditJob.forClip(owner, clip, clock.instant()));   // unique index fires here
            events.publishEvent(new JobQueued(job.getId()));
            return job.getId();
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new ApiException(ClipErrorCode.CLIP_BUSY);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(EditingErrorCode.JOB_ALREADY_ACTIVE);
        }
    }

    private long maxOutputBytes() {
        return jdbc.sql("SELECT value FROM app_settings WHERE key = 'max_output_bytes'").query(Long.class).single();
    }

    /**
     * Takes the next due job for this worker: it becomes PROCESSING with one more attempt, and its clip becomes
     * PROCESSING in the same transaction. Empty when nothing is due. Other workers skip a row we hold.
     */
    @Transactional
    public Optional<ClaimedJob> claim(String workerId) {
        while (true) {
            Optional<EditJob> next = jobs.lockNextDue(clock.instant());
            if (next.isEmpty()) {
                return Optional.empty();
            }
            EditJob job = next.get();
            Clip clip = clips.findById(job.getClip().getId()).orElse(null);
            if (clip == null || clip.getState() != ClipState.QUEUED) {
                // Should not happen (a QUEUED clip cannot be deleted), but a job must never run on a clip that
                // is not waiting for it.
                job.cancel("clip is not queued", clock.instant());
                continue;
            }
            job.markClaimed(workerId, clock.instant());
            clip.setState(ClipState.PROCESSING);
            return Optional.of(new ClaimedJob(job.getId(), clip.getId(), job.getOwner().getId(), job.getAttempts()));
        }
    }

    /** How many jobs wait and for how long the oldest has waited. Empty when nothing waits. */
    @Transactional(readOnly = true)
    public java.util.Optional<QueueStatus> status() {
        return jdbc.sql("""
                SELECT count(*) AS n, COALESCE(extract(epoch FROM now() - min(run_after))::bigint, 0) AS age
                FROM edit_jobs WHERE state = 'QUEUED' AND runner = 'APP' AND type = 'EDIT'
                """).query((rs, i) -> new QueueStatus(rs.getLong("n"), Math.max(0, rs.getLong("age")))).optional()
                .filter(s -> s.queued() > 0);
    }

    public record QueueStatus(long queued, long oldestWaitingSeconds) {
    }
}
