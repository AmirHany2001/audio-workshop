package com.split.editing;

import com.split.clip.ClipUploaded;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Every upload is turned into a finished clip right away, so it can be played, downloaded, merged and mixed without
 * being edited first. Runs inside the upload's transaction (a plain listener, not an after-commit one).
 */
@Component
class UploadPreparation {

    private final JobQueue queue;
    private final boolean enabled;

    UploadPreparation(JobQueue queue, @Value("${app.upload.prepare:true}") boolean enabled) {
        this.queue = queue;
        this.enabled = enabled;
    }

    @EventListener
    void on(ClipUploaded event) {
        if (enabled) {
            queue.prepare(event.ownerId(), event.clipId());
        }
    }
}
