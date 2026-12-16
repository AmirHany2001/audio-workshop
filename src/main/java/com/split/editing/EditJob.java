package com.split.editing;

import com.split.clip.Clip;
import com.split.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * One piece of background work (maps to "edit_jobs", V6). The columns for separation parameters are not mapped yet:
 * the tasks that use them map them. Written by hand, no Lombok.
 */
@Entity
@Table(name = "edit_jobs")
public class EditJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)   // the database numbers the jobs (GENERATED ALWAYS)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false, updatable = false)
    private User owner;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "clip_id", updatable = false)
    private Clip clip;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 10, updatable = false)
    private EditJobType type = EditJobType.EDIT;

    @Enumerated(EnumType.STRING)
    @Column(name = "runner", nullable = false, length = 6, updatable = false)
    private EditJobRunner runner = EditJobRunner.APP;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 12)
    private EditJobState state = EditJobState.QUEUED;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts = 3;

    @Column(name = "run_after", nullable = false)
    private Instant runAfter;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @Column(name = "locked_by", length = 60)
    private String lockedBy;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "error", length = 500)
    private String error;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected EditJob() {
    }

    /** A new EDIT job for the app runner, waiting from {@code now}. */
    public static EditJob forClip(User owner, Clip clip, Instant now) {
        EditJob job = new EditJob();
        job.owner = owner;
        job.clip = clip;
        job.runAfter = now;
        job.createdAt = now;
        return job;
    }

    /** The job is taken: PROCESSING, one more attempt, and who took it and when. */
    void markClaimed(String workerId, Instant now) {
        state = EditJobState.PROCESSING;
        attempts++;
        lockedAt = now;
        lockedBy = workerId;
        startedAt = now;
    }

    void cancel(String reason, Instant now) {
        state = EditJobState.CANCELLED;
        finishedAt = now;
        error = reason;
    }

    public Long getId() {
        return id;
    }

    public User getOwner() {
        return owner;
    }

    public Clip getClip() {
        return clip;
    }

    public EditJobType getType() {
        return type;
    }

    public EditJobRunner getRunner() {
        return runner;
    }

    public EditJobState getState() {
        return state;
    }

    public int getAttempts() {
        return attempts;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public Instant getRunAfter() {
        return runAfter;
    }

    public Instant getLockedAt() {
        return lockedAt;
    }

    public String getLockedBy() {
        return lockedBy;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public String getError() {
        return error;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
