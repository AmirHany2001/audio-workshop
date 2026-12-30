package com.split.separation;

import com.split.clip.ClipDownloads;
import com.split.clip.ClipStems;
import com.split.clip.ClipTitles;
import com.split.platform.ApiException;
import com.split.storage.StorageService;
import com.split.user.UserRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The person's side of a separation: start it, watch it, listen to a stem, keep a stem. Always owner-checked. */
@Service
public class SeparationService {

    private final JdbcClient jdbc;
    private final ClipStems clips;
    private final UserRepository users;
    private final StorageService storage;
    private final SeparationWorker worker;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final int dailyLimit;
    private final int maxDurationMs;

    SeparationService(JdbcClient jdbc, ClipStems clips, UserRepository users, StorageService storage,
            SeparationWorker worker, ApplicationEventPublisher events, Clock clock,
            @Value("${app.separation.daily-limit:5}") int dailyLimit,
            @Value("${app.separation.max-duration-ms:485000}") int maxDurationMs) {
        this.jdbc = jdbc;
        this.clips = clips;
        this.users = users;
        this.storage = storage;
        this.worker = worker;
        this.events = events;
        this.clock = clock;
        this.dailyLimit = dailyLimit;
        this.maxDurationMs = maxDurationMs;
    }

    public record Overview(boolean available, int remainingToday, int maxDurationMs, List<SeparationView> items) {
    }

    private boolean available() {
        return worker.isConfigured() && storage.canPresign();
    }

    @Transactional
    public SeparationView start(Long userId, UUID clipId, SeparationMode mode) {
        ClipStems.Source source = clips.requireDone(userId, clipId);
        if (!available()) {
            throw new ApiException(SeparationErrorCode.SEPARATION_UNAVAILABLE);
        }
        if (source.durationMs() > maxDurationMs) {
            throw new ApiException(SeparationErrorCode.SEPARATION_TOO_LONG);
        }
        // the same lock as an upload: two requests of one person cannot both count and both pass
        users.lockById(userId).orElseThrow(() -> new IllegalArgumentException("No such user " + userId));
        clips.requireFreeSlot(userId);
        boolean active = jdbc.sql("SELECT count(*) FROM separations WHERE owner_id = :o AND state IN ('QUEUED','RUNNING')")
                .param("o", userId).query(Long.class).single() > 0;
        if (active) {
            throw new ApiException(SeparationErrorCode.SEPARATION_ACTIVE);
        }
        if (usedToday(userId) >= dailyLimitOf(userId)) {
            throw new ApiException(SeparationErrorCode.SEPARATION_DAILY_LIMIT);
        }
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO separations (id, owner_id, clip_id, mode, state, created_at)
                VALUES (:id, :o, :c, :m, 'QUEUED', :now)
                """).param("id", id).param("o", userId).param("c", clipId).param("m", mode.name())
                .param("now", Timestamp.from(clock.instant())).update();
        events.publishEvent(new SeparationQueued());
        return get(userId, id);
    }

    @Transactional(readOnly = true)
    public Overview overview(Long userId, UUID clipId) {
        clips.requireDone(userId, clipId);
        List<UUID> ids = jdbc.sql("""
                SELECT id FROM separations WHERE owner_id = :o AND clip_id = :c AND state <> 'EXPIRED'
                ORDER BY created_at DESC LIMIT 10
                """).param("o", userId).param("c", clipId).query(UUID.class).list();
        return new Overview(available(), (int) Math.max(0, dailyLimitOf(userId) - usedToday(userId)), maxDurationMs,
                ids.stream().map(id -> get(userId, id)).toList());
    }

    @Transactional(readOnly = true)
    public SeparationView get(Long userId, UUID id) {
        List<SeparationView.Stem> stems = jdbc.sql("""
                SELECT stem, size_bytes, duration_ms, saved_at IS NOT NULL AS saved FROM separation_outputs
                WHERE separation_id = :id ORDER BY stem
                """).param("id", id)
                .query((rs, n) -> new SeparationView.Stem(rs.getString("stem"), rs.getLong("size_bytes"),
                        rs.getInt("duration_ms"), rs.getBoolean("saved")))
                .list();
        return jdbc.sql("SELECT * FROM separations WHERE id = :id AND owner_id = :o AND state <> 'EXPIRED'")
                .param("id", id).param("o", userId)
                .query((rs, n) -> new SeparationView(id, rs.getObject("clip_id", UUID.class), rs.getString("mode"),
                        rs.getString("state"), rs.getString("error_code"), instant(rs, "created_at"),
                        instant(rs, "expires_at"), stems))
                .optional().orElseThrow(SeparationService::notFound);
    }

    /** The reading step of a stem's audio: ownership and the range decision, no storage access yet. */
    @Transactional(readOnly = true)
    public ClipDownloads.Plan planAudio(Long userId, UUID id, String stem, String rangeHeader) {
        Output output = output(userId, id, stem, false);
        return ClipDownloads.choose(stem, output.key(), output.sizeBytes(), rangeHeader);
    }

    /** Keeps one stem as a normal clip (30 days, counted in the quota). */
    @Transactional
    public UUID save(Long userId, UUID id, String stem, String title) {
        Output output = output(userId, id, stem, true);
        if (output.saved()) {
            throw new ApiException(SeparationErrorCode.STEM_ALREADY_SAVED);
        }
        String fallback = ClipTitles.cleanOrDefault(output.sourceTitle() == null ? stem
                : output.sourceTitle() + " (" + stem + ")", stem);
        UUID clip = clips.keep(userId, output.sourceClipId(), ClipTitles.cleanOrDefault(title, fallback),
                output.key(), output.sizeBytes(), output.durationMs());
        jdbc.sql("UPDATE separation_outputs SET saved_at = :now WHERE separation_id = :id AND stem = :s")
                .param("now", Timestamp.from(clock.instant())).param("id", id).param("s", stem).update();
        return clip;
    }

    private record Output(String key, long sizeBytes, int durationMs, boolean saved, UUID sourceClipId,
            String sourceTitle) {
    }

    private Output output(Long userId, UUID id, String stem, boolean lock) {
        return jdbc.sql("""
                SELECT o.storage_key, o.size_bytes, o.duration_ms, o.saved_at IS NOT NULL AS saved, s.clip_id, c.title
                FROM separations s
                JOIN separation_outputs o ON o.separation_id = s.id
                LEFT JOIN clips c ON c.id = s.clip_id
                WHERE s.id = :id AND s.owner_id = :owner AND o.stem = :stem AND s.state = 'DONE' AND s.expires_at > :now
                """ + (lock ? " FOR UPDATE OF s" : ""))
                .param("id", id).param("owner", userId).param("stem", stem)
                .param("now", Timestamp.from(clock.instant()))
                .query((rs, n) -> new Output(rs.getString(1), rs.getLong(2), rs.getInt(3), rs.getBoolean(4),
                        rs.getObject(5, UUID.class), rs.getString(6)))
                .optional().orElseThrow(SeparationService::notFound);
    }

    /** The account's own number (set by the admin), else the default. */
    private long dailyLimitOf(Long userId) {
        return jdbc.sql("SELECT COALESCE(daily_splits_override, :d) FROM users WHERE id = :o")
                .param("d", dailyLimit).param("o", userId).query(Long.class).single();
    }

    private long usedToday(Long userId) {
        return jdbc.sql("SELECT count(*) FROM separations WHERE owner_id = :o AND created_at > :since")
                .param("o", userId).param("since", Timestamp.from(clock.instant().minus(Duration.ofHours(24))))
                .query(Long.class).single();
    }

    private static ApiException notFound() {
        return new ApiException(SeparationErrorCode.SEPARATION_NOT_FOUND);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
