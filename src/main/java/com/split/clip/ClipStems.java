package com.split.clip;

import com.split.platform.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the separation feature needs from clips: a finished clip to read, and a way to keep one stem as a clip. */
@Service
public class ClipStems {

    private final ClipRepository clips;
    private final QuotaService quota;
    private final JdbcClient jdbc;
    private final Clock clock;

    ClipStems(ClipRepository clips, QuotaService quota, JdbcClient jdbc, Clock clock) {
        this.clips = clips;
        this.quota = quota;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record Source(String title, String audioKey, int durationMs) {
    }

    /** The caller's finished clip. Someone else's clip is "not found", like everywhere else. */
    @Transactional(readOnly = true)
    public Source requireDone(Long userId, UUID clipId) {
        Clip clip = clips.findOwned(clipId, userId)
                .orElseThrow(() -> new ApiException(ClipErrorCode.CLIP_NOT_FOUND));
        if (clip.getState() != ClipState.DONE || clip.getOutputKey() == null || clip.getOutputDurationMs() == null) {
            throw new ApiException(ClipErrorCode.CLIP_NOT_READY);
        }
        return new Source(clip.getTitle(), clip.getOutputKey(), clip.getOutputDurationMs());
    }

    /** Fails early when not even one result could be saved, so nobody waits for nothing (ADR-012). */
    @Transactional(readOnly = true)
    public void requireFreeSlot(Long userId) {
        QuotaView view = quota.viewOf(userId);
        if (view.clipsUsed() >= view.clipsMax() || view.bytesUsed() >= view.bytesMax()) {
            throw new ApiException(ClipErrorCode.QUOTA_EXCEEDED);
        }
    }

    /** The stem's file becomes the file of a new finished clip: no copy. Joins the caller's transaction. */
    @Transactional
    public UUID keep(Long userId, UUID sourceClipId, String title, String key, long sizeBytes, int durationMs) {
        Clip clip = quota.reserveForMerge(userId, title, sizeBytes);
        Instant now = clock.instant();
        long days = jdbc.sql("SELECT value FROM app_settings WHERE key = 'retention_days'").query(Long.class).single();
        clip.markDone(key, sizeBytes, durationMs, now, now.plus(Duration.ofDays(days)));
        clips.saveAndFlush(clip);
        if (sourceClipId != null) {
            jdbc.sql("INSERT INTO clip_sources (derived_clip_id, position, source_clip_id) VALUES (:d, 0, :s)")
                    .param("d", clip.getId()).param("s", sourceClipId).update();
        }
        return clip.getId();
    }
}
