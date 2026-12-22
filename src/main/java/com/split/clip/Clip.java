package com.split.clip;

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
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * An uploaded audio file and, after a job, its result (metadata only: the bytes are in object storage under
 * sourceKey and outputKey). Maps to "clips" (V5). The columns for operations and reminders are mapped by the tasks
 * that use them. Written by hand, no Lombok.
 */
@Entity
@Table(name = "clips")
public class Clip {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)   // made in Java, so the id is known before the insert
    private UUID id;

    // LAZY: loading a clip must not load the user too. No cascade: a clip never creates or deletes a user.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false, updatable = false)
    private User owner;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 16)
    private ClipState state = ClipState.PENDING_UPLOAD;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Column(name = "source_key", length = 200)
    private String sourceKey;

    @Column(name = "source_size_bytes")
    private Long sourceSizeBytes;

    @Column(name = "source_duration_ms")
    private Integer sourceDurationMs;

    @Column(name = "output_key", length = 200)
    private String outputKey;

    @Column(name = "output_size_bytes")
    private Long outputSizeBytes;

    @Column(name = "output_duration_ms")
    private Integer outputDurationMs;

    @Column(name = "quota_bytes", nullable = false)
    private long quotaBytes;

    @Column(name = "error_code", length = 40)
    private String errorCode;

    /** Optimistic locking: two writers of one clip, the second gets an OptimisticLockingFailureException. */
    /** The operations of the latest edit, as JSON text (jsonb in the table). Read and written as text on purpose. */
    @org.hibernate.annotations.ColumnTransformer(read = "ops::text", write = "?::jsonb")
    @Column(name = "ops", columnDefinition = "jsonb")
    private String ops;

    @Column(name = "ops_version", nullable = false)
    private int opsVersion = 1;

    @Version
    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "done_at")
    private Instant doneAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    /** Set by {@code ClipRetention} when the reminder mail really left; cleared when a new result starts a new life. */
    @Column(name = "reminder_7d_sent_at")
    private Instant firstReminderSentAt;

    @Column(name = "reminder_2d_sent_at")
    private Instant secondReminderSentAt;

    protected Clip() {
    }

    /** A new clip that has reserved {@code quotaBytes} of its owner's space and is waiting for its upload. */
    public static Clip reserve(User owner, String title, String originalFilename, long quotaBytes, Instant now) {
        Clip clip = new Clip();
        clip.owner = owner;
        clip.title = title;
        clip.originalFilename = originalFilename;
        clip.quotaBytes = quotaBytes;
        clip.createdAt = now;
        return clip;
    }

    /**
     * A new clip that a merge will produce: it has no upload, so it starts QUEUED with the room for its result already
     * reserved. Its sources are in clip_sources.
     */
    public static Clip forMerge(User owner, String title, long quotaBytes, Instant now) {
        Clip clip = reserve(owner, title, "merge", quotaBytes, now);
        clip.state = ClipState.QUEUED;
        return clip;
    }

    /** The job produced the result. The row's CHECK needs the output, the finish time and the expiry together. */
    public void markDone(String outputKey, long sizeBytes, int durationMs, Instant now, Instant expiresAt) {
        this.state = ClipState.DONE;
        this.outputKey = outputKey;
        this.outputSizeBytes = sizeBytes;
        this.outputDurationMs = durationMs;
        this.quotaBytes = sizeBytes;   // the reservation becomes the real size
        // sourceKey stays until the source object is really deleted: it is the marker the sweep uses if the delete fails
        this.doneAt = now;
        this.expiresAt = expiresAt;
        this.firstReminderSentAt = null;
        this.secondReminderSentAt = null;
        this.errorCode = null;
    }

    /** The source object is gone: forget its key (only if it is still the one that was deleted). */
    public void clearSourceKey(String deletedKey) {
        if (deletedKey != null && deletedKey.equals(this.sourceKey)) {
            this.sourceKey = null;
        }
    }

    /** The job failed for good: the space is free again at once (quota 0). */
    public void markFailed(String errorCode) {
        this.state = ClipState.FAILED;
        this.errorCode = errorCode;
        this.quotaBytes = 0;
    }

    public String getOps() {
        return ops;
    }

    /** Remembers what the edit asked for. A change in the JSON shape means a new opsVersion and a reader for the old one. */
    public void setOps(String opsJson) {
        this.ops = opsJson;
    }

    /**
     * Starts another edit on a finished clip: its result becomes the source, and stays in place (it is only removed once
     * the new result exists). The reservation covers the old result plus the room the new one may need.
     */
    public void beginReedit(String opsJson, long reservedBytes) {
        this.sourceKey = this.outputKey;
        this.sourceSizeBytes = this.outputSizeBytes;
        this.sourceDurationMs = this.outputDurationMs;
        this.ops = opsJson;
        this.quotaBytes = reservedBytes;
        this.errorCode = null;
    }

    /** The user tries again after a failure: the kept source is used again, and room is reserved for the result. */
    public void beginRetry(String opsJson, long reservedBytes) {
        this.ops = opsJson;
        this.quotaBytes = reservedBytes;
        this.errorCode = null;
    }

    /** A later edit failed: the clip goes back to its last good result and remembers why the edit did not happen. */
    public void restoreAfterFailedReedit(String errorCode) {
        this.state = ClipState.DONE;
        this.sourceKey = null;
        this.quotaBytes = this.outputSizeBytes == null ? 0 : this.outputSizeBytes;
        this.errorCode = errorCode;
    }

    public UUID getId() {
        return id;
    }

    public User getOwner() {
        return owner;
    }

    public ClipState getState() {
        return state;
    }

    public void setState(ClipState state) {
        this.state = state;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    /** The upload names the file only after the room was reserved (the body is read later), so the names are set then. */
    public void setNames(String title, String originalFilename) {
        this.title = title;
        this.originalFilename = originalFilename;
    }

    public String getSourceKey() {
        return sourceKey;
    }

    public void setSourceKey(String sourceKey) {
        this.sourceKey = sourceKey;
    }

    public Long getSourceSizeBytes() {
        return sourceSizeBytes;
    }

    public void setSourceSizeBytes(Long sourceSizeBytes) {
        this.sourceSizeBytes = sourceSizeBytes;
    }

    public Integer getSourceDurationMs() {
        return sourceDurationMs;
    }

    public void setSourceDurationMs(Integer sourceDurationMs) {
        this.sourceDurationMs = sourceDurationMs;
    }

    public String getOutputKey() {
        return outputKey;
    }

    public Long getOutputSizeBytes() {
        return outputSizeBytes;
    }

    public Integer getOutputDurationMs() {
        return outputDurationMs;
    }

    public long getQuotaBytes() {
        return quotaBytes;
    }

    public void setQuotaBytes(long quotaBytes) {
        this.quotaBytes = quotaBytes;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }

    public int getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDoneAt() {
        return doneAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
