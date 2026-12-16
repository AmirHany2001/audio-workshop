package com.split.clip;

import java.util.UUID;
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

    ClipWriter(ClipRepository clips) {
        this.clips = clips;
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
    }

    /** The upload did not become a clip: the row goes, so the reserved space is free again at once. */
    @Transactional
    void abandon(UUID clipId) {
        clips.deleteById(clipId);
    }
}
