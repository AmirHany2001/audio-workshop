package com.split.clip;

import com.split.platform.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reading clips for their owner. Read-only transactions, no lazy loading is needed (the owner is never touched). */
@Service
public class ClipQueries {

    /** A hard cap: the list never grows without limit (the quota keeps real accounts far below it). */
    static final int LIST_CAP = 100;

    private final ClipRepository clips;
    private final QuotaService quota;

    ClipQueries(ClipRepository clips, QuotaService quota) {
        this.clips = clips;
        this.quota = quota;
    }

    @Transactional(readOnly = true)
    ClipListResponse list(Long userId) {
        List<ClipResponse> rows = clips.newest(userId, PageRequest.of(0, LIST_CAP)).stream()
                .map(ClipResponse::of).toList();
        return new ClipListResponse(rows, quota.viewOf(userId));
    }

    @Transactional(readOnly = true)
    public ClipResponse get(Long userId, UUID id) {
        return clips.findOwned(id, userId).map(ClipResponse::of)
                .orElseThrow(() -> new ApiException(ClipErrorCode.CLIP_NOT_FOUND));
    }
}
