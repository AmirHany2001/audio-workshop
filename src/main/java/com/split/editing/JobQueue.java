package com.split.editing;

import com.split.clip.Clip;
import com.split.clip.ClipErrorCode;
import com.split.clip.ClipRepository;
import com.split.clip.ClipState;
import com.split.platform.ApiException;
import com.split.user.User;
import com.split.user.UserRepository;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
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

    JobQueue(EditJobRepository jobs, ClipRepository clips, UserRepository users, Clock clock,
            ApplicationEventPublisher events) {
        this.jobs = jobs;
        this.clips = clips;
        this.users = users;
        this.clock = clock;
        this.events = events;
    }

    /**
     * Puts the clip's edit in the queue. The clip must be the caller's and UPLOADED. A second submit, even at the
     * same instant, is refused: the clip's version check stops a concurrent change, and the database's unique index
     * is the last line of defence.
     */
    @Transactional
    public Long enqueue(Long ownerId, UUID clipId) {
        Clip clip = clips.findOwned(clipId, ownerId).orElseThrow(() -> new ApiException(ClipErrorCode.CLIP_NOT_FOUND));
        if (clip.getState() != ClipState.UPLOADED) {
            throw new ApiException(ClipErrorCode.CLIP_NOT_READY);
        }
        User owner = users.getReferenceById(ownerId);
        try {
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
}
