package com.split.editing;

import com.split.clip.Clip;
import com.split.clip.ClipErrorCode;
import com.split.clip.ClipRepository;
import com.split.clip.ClipState;
import com.split.clip.QuotaService;
import com.split.platform.ApiException;
import com.split.sound.SoundCatalog;
import com.split.sound.SoundErrorCode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Plays saved clips at the same time into a NEW clip: each with its own volume (0 to 200%) and its own start time.
 * Same rules as a merge for ownership, state, quota and protection of the inputs; the result is as long as the latest
 * end of any input.
 */
@Service
public class MixService {

    private static final long BYTES_PER_SECOND = 24_000;
    private static final long HEADROOM_BYTES = 256 * 1024;

    private final ClipRepository clips;
    private final QuotaService quota;
    private final JdbcClient jdbc;
    private final EditJobRepository jobs;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final SoundCatalog sounds;
    private final long maxMixMs;

    MixService(ClipRepository clips, QuotaService quota, JdbcClient jdbc, EditJobRepository jobs, Clock clock,
            ApplicationEventPublisher events, SoundCatalog sounds, @Value("${app.edits.max-merge-ms:1200000}") long maxMixMs) {
        this.clips = clips;
        this.quota = quota;
        this.jdbc = jdbc;
        this.jobs = jobs;
        this.clock = clock;
        this.events = events;
        this.sounds = sounds;
        this.maxMixMs = maxMixMs;
    }

    /** The result is as long as the latest end. */
    static long resultLengthMs(List<Long> startsMs, List<Long> lengthsMs) {
        long end = 0;
        for (int i = 0; i < startsMs.size(); i++) {
            end = Math.max(end, startsMs.get(i) + lengthsMs.get(i));
        }
        return end;
    }

    /**
     * @return the id of the new clip (QUEUED)
     * @throws ApiException 422 for the rules of the request, 404 for a clip that is not the caller's, 409 when a clip
     *         is not finished or is being changed, QUOTA_EXCEEDED when there is no room
     */
    @Transactional
    public UUID enqueue(Long ownerId, List<MixRequest.Input> requested) {
        if (requested == null || requested.size() < MergeService.MIN_INPUTS || requested.size() > MergeService.MAX_INPUTS) {
            throw new ApiException(EditingErrorCode.MIX_INVALID_INPUTS);
        }
        List<BigDecimal> gains = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        for (MixRequest.Input in : requested) {
            double gain = in.gain() == null ? 1.0 : in.gain();
            int start = in.startMs() == null ? 0 : in.startMs();
            if ((in.clipId() == null) == (in.soundId() == null)   // exactly one of the two
                    || Double.isNaN(gain) || gain < 0 || gain > 2.0 || start < 0 || start > maxMixMs) {
                throw new ApiException(EditingErrorCode.MIX_INVALID_INPUTS);
            }
            gains.add(BigDecimal.valueOf(gain).setScale(2, RoundingMode.HALF_UP));
            starts.add(start);
        }
        if (requested.stream().allMatch(in -> in.clipId() == null)) {
            throw new ApiException(EditingErrorCode.MIX_INVALID_INPUTS);   // at least one of the user's own clips
        }
        Map<UUID, Clip> inputs = new LinkedHashMap<>();
        Map<UUID, SoundCatalog.ActiveSound> usedSounds = new LinkedHashMap<>();
        for (MixRequest.Input in : requested) {
            if (in.soundId() != null) {
                usedSounds.computeIfAbsent(in.soundId(), id -> sounds.activeById(id)
                        .orElseThrow(() -> new ApiException(SoundErrorCode.SOUND_NOT_FOUND)));
            } else if (!inputs.containsKey(in.clipId())) {
                inputs.put(in.clipId(), clips.findOwned(in.clipId(), ownerId)
                        .orElseThrow(() -> new ApiException(ClipErrorCode.CLIP_NOT_FOUND)));
            }
        }
        List<Long> lengths = new ArrayList<>();
        for (MixRequest.Input in : requested) {
            if (in.soundId() != null) {
                lengths.add((long) usedSounds.get(in.soundId()).durationMs());
                continue;
            }
            Clip c = inputs.get(in.clipId());
            if (c.getState() != ClipState.DONE || c.getOutputDurationMs() == null || c.getOutputKey() == null) {
                throw new ApiException(ClipErrorCode.CLIP_NOT_READY);
            }
            lengths.add((long) c.getOutputDurationMs());
        }
        long resultMs = resultLengthMs(starts.stream().map(Integer::longValue).toList(), lengths);
        if (resultMs > maxMixMs) {
            throw new ApiException(EditingErrorCode.MIX_TOO_LONG);
        }
        long room = Math.min(maxOutputBytes(), resultMs / 1000 * BYTES_PER_SECOND + HEADROOM_BYTES);
        try {
            for (Clip c : inputs.values()) {   // same guard as a merge: see MergeService
                int changed = jdbc.sql("UPDATE clips SET version = version + 1 WHERE id = :id AND version = :v")
                        .param("id", c.getId()).param("v", c.getVersion()).update();
                if (changed != 1) {
                    throw new ApiException(ClipErrorCode.CLIP_BUSY);
                }
            }
            List<String> names = requested.stream().map(in -> in.soundId() != null
                    ? usedSounds.get(in.soundId()).nameEn() : inputs.get(in.clipId()).getTitle()).toList();
            String title = "Mix: " + String.join(" + ", names);
            Clip mixed = quota.reserveForMerge(ownerId, title.length() <= 200 ? title : title.substring(0, 199) + "…", room);
            clips.saveAndFlush(mixed);
            for (int i = 0; i < requested.size(); i++) {
                jdbc.sql("""
                        INSERT INTO clip_sources (derived_clip_id, position, source_clip_id, source_sound_id, gain, start_offset_ms)
                        VALUES (:d, :p, :s, :snd, :g, :o)
                        """).param("d", mixed.getId()).param("p", i).param("s", requested.get(i).clipId())
                        .param("snd", requested.get(i).soundId())
                        .param("g", gains.get(i)).param("o", starts.get(i)).update();
            }
            EditJob job = jobs.saveAndFlush(EditJob.forClip(mixed.getOwner(), mixed, clock.instant()));
            jdbc.sql("UPDATE edit_jobs SET params = jsonb_build_object('kind', 'mix') WHERE id = :id")
                    .param("id", job.getId()).update();
            events.publishEvent(new JobQueued(job.getId()));
            return mixed.getId();
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new ApiException(ClipErrorCode.CLIP_BUSY);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(EditingErrorCode.JOB_ALREADY_ACTIVE);
        }
    }

    private long maxOutputBytes() {
        return jdbc.sql("SELECT value FROM app_settings WHERE key = 'max_output_bytes'").query(Long.class).single();
    }
}
