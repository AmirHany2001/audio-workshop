package com.split.clip;

import com.split.platform.ApiException;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The two short database steps around an upload. They live in their own bean so each one is a real transaction
 * (a call from inside the same class would skip the proxy), and so no transaction is open while the file is copied
 * or probed.
 */
@Service
class ClipWriter {

    private final ClipRepository clips;

    private final ApplicationEventPublisher events;

    ClipWriter(ClipRepository clips, ApplicationEventPublisher events) {
        this.clips = clips;
        this.events = events;
    }

    /** The upload worked: the clip becomes UPLOADED and its reservation shrinks to what its result can need. */
    @Transactional
    void markUploaded(UUID clipId, String title, String originalFilename, String sourceKey, long sizeBytes, int durationMs, long quotaBytes) {
        Clip clip = clips.findById(clipId).orElseThrow();
        clip.setNames(title, originalFilename);
        clip.setState(ClipState.UPLOADED);
        clip.setSourceKey(sourceKey);
        clip.setSourceSizeBytes(sizeBytes);
        clip.setSourceDurationMs(durationMs);
        clip.setQuotaBytes(quotaBytes);
        events.publishEvent(new ClipUploaded(clip.getOwner().getId(), clipId));
    }

    /** The upload did not become a clip: the row goes, so the reserved space is free again at once. */
    @Transactional
    void abandon(UUID clipId) {
        clips.deleteById(clipId);
    }

    /** Step 1. Work in progress (an upload, a queued or running job) cannot be deleted from under itself. */
    @Transactional
    Keys markDeleted(Long userId, UUID id) {
        Clip clip = clips.findOwned(id, userId).orElseThrow(() -> new ApiException(ClipErrorCode.CLIP_NOT_FOUND));
        switch (clip.getState()) {
            case PENDING_UPLOAD, QUEUED, PROCESSING -> throw new ApiException(ClipErrorCode.CLIP_BUSY);
            default -> {
                // UPLOADED, DONE, FAILED, EXPIRED may be deleted
            }
        }
        if (clips.isInputOfActiveMerge(id)) {
            throw new ApiException(ClipErrorCode.CLIP_BUSY);
        }
        clip.setState(ClipState.DELETED);
        clip.setQuotaBytes(0);
        return new Keys(clip.getSourceKey(), clip.getOutputKey());
    }

    /** Step 3. */
    @Transactional
    void removeRow(UUID id) {
        clips.deleteById(id);
    }

    record Keys(String source, String output) {
    }
}
