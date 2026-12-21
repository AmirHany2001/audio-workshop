package com.split.clip;

import com.split.platform.ApiException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Changes the title of one of the caller's clips. Only the title: files, state and quota are not touched. */
@Service
class ClipRenamer {

    private final ClipRepository clips;

    ClipRenamer(ClipRepository clips) {
        this.clips = clips;
    }

    /**
     * @throws ApiException CLIP_NOT_FOUND (also for someone else's clip), CLIP_INVALID_TITLE, CLIP_BUSY while a job or
     *         an upload is working on the clip (the job rewrites the row when it finishes, so a new title could be lost)
     */
    @Transactional
    void rename(Long userId, UUID id, String rawTitle) {
        String title = ClipTitles.clean(rawTitle);
        Clip clip = clips.findOwned(id, userId).orElseThrow(() -> new ApiException(ClipErrorCode.CLIP_NOT_FOUND));
        if (clip.getState() == ClipState.PENDING_UPLOAD || clip.getState() == ClipState.QUEUED
                || clip.getState() == ClipState.PROCESSING) {
            throw new ApiException(ClipErrorCode.CLIP_BUSY);
        }
        clip.setTitle(title);
    }
}
