package com.split.clip;

import com.split.platform.ApiException;
import com.split.user.User;
import com.split.user.UserRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gives a user room for a new clip without ever letting them pass their limits, even when several uploads arrive
 * at the same moment.
 *
 * <p>The race: the limit is 3 and the user has 2. Two requests both count "2", both see room, both insert: now 4.
 * Each check was right on its own, the pair was wrong. The cure is to make "count, then insert" one step that two
 * requests of the same user cannot interleave: lock the USER row first (the second request waits there), THEN count.
 * The order matters: a count taken before the lock can already be out of date when the lock is granted. The lock is
 * held only for this short transaction (never during the file upload), and it only blocks the same user.
 */
@Service
public class QuotaService {

    private final UserRepository users;
    private final ClipRepository clips;
    private final LimitsService limits;
    private final Clock clock;

    QuotaService(UserRepository users, ClipRepository clips, LimitsService limits, Clock clock) {
        this.users = users;
        this.clips = clips;
        this.limits = limits;
        this.clock = clock;
    }

    /**
     * Reserves room for one new clip and creates it as PENDING_UPLOAD. It reserves the largest result a clip can
     * have (max_output_bytes); the upload step shrinks the reservation once the real duration is known.
     *
     * @throws ApiException QUOTA_EXCEEDED when the clip count or the byte total would pass the limit
     */
    @Transactional
    Clip reserve(Long userId, String title, String originalFilename) {
        // 1. Lock first. A second request of the same user waits on this line until we commit.
        User user = users.lockById(userId)
                .orElseThrow(() -> new IllegalArgumentException("No such user " + userId));
        // 2. Count only after the lock is ours, so the numbers are the latest committed ones.
        EffectiveLimits allowed = limits.forUser(user);
        QuotaUsage used = clips.usageOf(userId, ClipState.freeOfQuota());
        if (used.clips() + 1 > allowed.maxClips() || used.bytes() + allowed.maxOutputBytes() > allowed.maxBytes()) {
            throw new ApiException(ClipErrorCode.QUOTA_EXCEEDED);
        }
        // 3. Insert in the same transaction. The commit that follows releases the lock.
        return clips.save(Clip.reserve(user, title, originalFilename, allowed.maxOutputBytes(), clock.instant()));
    }

    /**
     * Creates the clip a merge will produce (QUEUED, no upload), after checking the clip count and the bytes under the
     * same user-row lock as an upload. Joins the caller's transaction: the lock is held until that commits.
     *
     * @throws ApiException QUOTA_EXCEEDED
     */
    @Transactional
    public Clip reserveForMerge(Long userId, String title, long reservedBytes) {
        User user = users.lockById(userId)
                .orElseThrow(() -> new IllegalArgumentException("No such user " + userId));
        EffectiveLimits allowed = limits.forUser(user);
        QuotaUsage used = clips.usageOf(userId, ClipState.freeOfQuota());
        if (used.clips() + 1 > allowed.maxClips() || used.bytes() + reservedBytes > allowed.maxBytes()) {
            throw new ApiException(ClipErrorCode.QUOTA_EXCEEDED);
        }
        return clips.save(Clip.forMerge(user, title, reservedBytes, clock.instant()));
    }

    /**
     * Checks that the account can hold {@code additionalBytes} more, under the same user-row lock as an upload, so two
     * edits at once cannot both pass. Joins the caller's transaction: the lock is held until that commits.
     *
     * @throws ApiException QUOTA_EXCEEDED
     */
    @Transactional
    public void ensureRoomFor(Long userId, long additionalBytes) {
        User user = users.lockById(userId)
                .orElseThrow(() -> new IllegalArgumentException("No such user " + userId));
        EffectiveLimits allowed = limits.forUser(user);
        QuotaUsage used = clips.usageOf(userId, ClipState.freeOfQuota());
        if (used.bytes() + additionalBytes > allowed.maxBytes()) {
            throw new ApiException(ClipErrorCode.QUOTA_EXCEEDED);
        }
    }

    /** What the account occupies now (for the clip list and the "X of Y used" display). */
    @Transactional(readOnly = true)
    QuotaUsage usageOf(Long userId) {
        return clips.usageOf(userId, ClipState.freeOfQuota());
    }

    /** Usage and limits together, for the clip list. */
    @Transactional(readOnly = true)
    QuotaView viewOf(Long userId) {
        User user = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("No such user " + userId));
        EffectiveLimits allowed = limits.forUser(user);
        QuotaUsage used = clips.usageOf(userId, ClipState.freeOfQuota());
        return new QuotaView(used.clips(), allowed.maxClips(), used.bytes(), allowed.maxBytes());
    }
}
