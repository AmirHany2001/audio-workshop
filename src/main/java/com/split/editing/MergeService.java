package com.split.editing;

import com.split.clip.Clip;
import com.split.clip.ClipErrorCode;
import com.split.clip.ClipRepository;
import com.split.clip.ClipState;
import com.split.clip.QuotaService;
import com.split.platform.ApiException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Joins saved clips one after another into a NEW clip, with a crossfade (an overlap where the first fades out while
 * the next fades in). The inputs are never changed: the result is its own row and its own file, and {@code clip_sources}
 * only remembers where it came from. Every input is checked here, in one place: it must be the caller's (someone
 * else's, or a missing one, is a 404 so nothing is revealed) and finished (DONE).
 */
@Service
public class MergeService {

    public static final int MIN_INPUTS = 2;
    public static final int MAX_INPUTS = 10;
    public static final int DEFAULT_CROSSFADE_MS = 2000;
    public static final int MAX_CROSSFADE_MS = 5000;
    /** About 192 kbit/s: bytes of MP3 per second of audio, plus a little for the header. */
    private static final long BYTES_PER_SECOND = 24_000;
    private static final long HEADROOM_BYTES = 256 * 1024;

    private final ClipRepository clips;
    private final QuotaService quota;
    private final JdbcClient jdbc;
    private final EditJobRepository jobs;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final long maxMergeMs;

    MergeService(ClipRepository clips, QuotaService quota, JdbcClient jdbc, EditJobRepository jobs,
            Clock clock, ApplicationEventPublisher events, @Value("${app.edits.max-merge-ms:1200000}") long maxMergeMs) {
        this.clips = clips;
        this.quota = quota;
        this.jdbc = jdbc;
        this.jobs = jobs;
        this.clock = clock;
        this.events = events;
        this.maxMergeMs = maxMergeMs;
    }

    /** The length of the merged result: the clips added up, less one crossfade for every join. */
    static long resultLengthMs(long totalMs, int clipCount, int crossfadeMs) {
        return totalMs - (long) (clipCount - 1) * crossfadeMs;
    }

    /**
     * Creates the new clip (QUEUED) and its job, and remembers the sources. Returns the id of the new clip.
     *
     * @param ids the clips in the order they are joined; the same clip may appear twice
     * @param crossfadeMs null for the default of 2 seconds
     * @throws ApiException 422 for the rules of the request, 404 for a clip that is not the caller's, 409 when a clip
     *         is not finished or is being changed right now, QUOTA_EXCEEDED when there is no room
     */
    @Transactional
    public UUID enqueue(Long ownerId, List<UUID> ids, Integer crossfadeMs) {
        if (ids == null || ids.size() < MIN_INPUTS || ids.size() > MAX_INPUTS) {
            throw new ApiException(EditingErrorCode.MERGE_INVALID_INPUTS);
        }
        int crossfade = crossfadeMs == null ? DEFAULT_CROSSFADE_MS : crossfadeMs;
        if (crossfade < 0 || crossfade > MAX_CROSSFADE_MS) {
            throw new ApiException(EditingErrorCode.MERGE_INVALID_CROSSFADE);
        }
        Map<UUID, Clip> inputs = new LinkedHashMap<>();
        for (UUID id : ids) {
            if (!inputs.containsKey(id)) {
                inputs.put(id, clips.findOwned(id, ownerId).orElseThrow(() -> new ApiException(ClipErrorCode.CLIP_NOT_FOUND)));
            }
        }
        long total = 0;
        for (UUID id : ids) {
            Clip c = inputs.get(id);
            if (c.getState() != ClipState.DONE || c.getOutputDurationMs() == null || c.getOutputKey() == null) {
                throw new ApiException(ClipErrorCode.CLIP_NOT_READY);
            }
            if (crossfade > 0 && c.getOutputDurationMs() < 2L * crossfade) {
                throw new ApiException(EditingErrorCode.MERGE_CLIP_TOO_SHORT_FOR_CROSSFADE);
            }
            total += c.getOutputDurationMs();
        }
        long resultMs = resultLengthMs(total, ids.size(), crossfade);
        if (resultMs > maxMergeMs) {
            throw new ApiException(EditingErrorCode.MERGE_TOO_LONG);
        }
        long room = Math.min(maxOutputBytes(), resultMs / 1000 * BYTES_PER_SECOND + HEADROOM_BYTES);
        try {
            // A new version for every input, written NOW and only if nobody changed it since we read it (a finishing
            // job also writes to its clip just after DONE). The row stays locked until we commit, so anyone changing
            // one of them at the same moment fails its own save instead of pulling the file from under this merge.
            for (Clip c : inputs.values()) {
                int changed = jdbc.sql("UPDATE clips SET version = version + 1 WHERE id = :id AND version = :v")
                        .param("id", c.getId()).param("v", c.getVersion()).update();
                if (changed != 1) {
                    throw new ApiException(ClipErrorCode.CLIP_BUSY);
                }
            }
            Clip merged = quota.reserveForMerge(ownerId, title(ids, inputs), room);
            clips.saveAndFlush(merged);
            for (int i = 0; i < ids.size(); i++) {
                jdbc.sql("INSERT INTO clip_sources (derived_clip_id, position, source_clip_id) VALUES (:d, :p, :s)")
                        .param("d", merged.getId()).param("p", i).param("s", ids.get(i)).update();
            }
            EditJob job = jobs.saveAndFlush(EditJob.forClip(merged.getOwner(), merged, clock.instant()));
            jdbc.sql("UPDATE edit_jobs SET params = jsonb_build_object('crossfadeMs', :cf) WHERE id = :id")
                    .param("cf", crossfade).param("id", job.getId()).update();
            events.publishEvent(new JobQueued(job.getId()));
            return merged.getId();
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new ApiException(ClipErrorCode.CLIP_BUSY);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(EditingErrorCode.JOB_ALREADY_ACTIVE);
        }
    }

    private static String title(List<UUID> ids, Map<UUID, Clip> inputs) {
        List<String> names = new ArrayList<>();
        for (UUID id : ids) {
            names.add(inputs.get(id).getTitle());
        }
        String joined = "Merge: " + String.join(" + ", names);
        return joined.length() <= 200 ? joined : joined.substring(0, 199) + "…";
    }

    private long maxOutputBytes() {
        return jdbc.sql("SELECT value FROM app_settings WHERE key = 'max_output_bytes'").query(Long.class).single();
    }
}
