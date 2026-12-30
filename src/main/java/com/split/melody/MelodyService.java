package com.split.melody;

import com.split.clip.ClipStems;
import com.split.platform.ApiException;
import com.split.user.UserRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Accepting and listing melodies. */
@Service
public class MelodyService {

    private static final int MAX_TEXT = 1_000;

    private final JdbcClient jdbc;
    private final Composer composer;
    private final ClipStems clips;
    private final UserRepository users;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final int dailyLimit;
    private final JsonMapper json;

    MelodyService(JdbcClient jdbc, Composer composer, ClipStems clips, UserRepository users,
            ApplicationEventPublisher events, Clock clock, JsonMapper json,
            @Value("${app.melody.daily-limit}") int dailyLimit) {
        this.jdbc = jdbc;
        this.composer = composer;
        this.clips = clips;
        this.users = users;
        this.events = events;
        this.clock = clock;
        this.dailyLimit = dailyLimit;
        this.json = json;
    }

    public record Overview(boolean available, int remainingToday, int maxChars, List<MelodyView> items) {
    }

    @Transactional
    public MelodyView start(Long userId, String lyrics, Choices choices) {
        if (!composer.isConfigured()) {
            throw new ApiException(MelodyErrorCode.MELODY_UNAVAILABLE);
        }
        String text = clean(lyrics);
        int chars = text.codePointCount(0, text.length());
        if (chars == 0 || chars > MAX_TEXT) {
            throw new ApiException(MelodyErrorCode.MELODY_TEXT_INVALID);
        }
        // the same lock as an upload: two requests of one person cannot both count and both pass
        users.lockById(userId).orElseThrow(() -> new IllegalArgumentException("No such user " + userId));
        clips.requireFreeSlot(userId);
        boolean active = jdbc.sql("SELECT count(*) FROM melodies WHERE owner_id = :o AND state IN ('QUEUED','RUNNING')")
                .param("o", userId).query(Long.class).single() > 0;
        if (active) {
            throw new ApiException(MelodyErrorCode.MELODY_ACTIVE);
        }
        if (usedToday(userId) >= limitOf(userId)) {
            throw new ApiException(MelodyErrorCode.MELODY_DAILY_LIMIT);
        }
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO melodies (id, owner_id, lyrics, chars, mood, speed, style, instrument, maqam, state,
                                      created_at)
                VALUES (:id, :o, :l, :n, :mood, :speed, :style, :instrument, :maqam, 'QUEUED', :now)
                """).param("id", id).param("o", userId).param("l", text).param("n", chars)
                .param("mood", choices.mood().name()).param("speed", choices.speed().name())
                .param("style", choices.style().name()).param("instrument", choices.instrument().name())
                .param("maqam", choices.maqam().name()).param("now", Timestamp.from(clock.instant())).update();
        events.publishEvent(new MelodyQueued(id));
        return new MelodyView(id, "QUEUED", null, choices, null, clock.instant(), null);
    }

    @Transactional(readOnly = true)
    public Overview overview(Long userId) {
        List<MelodyView> items = jdbc.sql("""
                SELECT m.id, m.state, m.error_code, m.mood, m.speed, m.style, m.instrument, m.maqam, m.clip_id,
                       m.created_at, CASE WHEN c.state = 'DONE' THEN m.words END AS words
                FROM melodies m LEFT JOIN clips c ON c.id = m.clip_id
                WHERE m.owner_id = :o ORDER BY m.created_at DESC LIMIT 5
                """).param("o", userId).query((rs, n) -> view(rs)).list();
        return new Overview(composer.isConfigured(), (int) Math.max(0, limitOf(userId) - usedToday(userId)), MAX_TEXT,
                items);
    }

    /** The account's own number (set by the admin), else the default. */
    private long limitOf(Long userId) {
        return jdbc.sql("SELECT COALESCE(daily_melodies_override, :d) FROM users WHERE id = :o")
                .param("d", dailyLimit).param("o", userId).query(Long.class).single();
    }

    /** A failed one does not count: the person got nothing for it. */
    private long usedToday(Long userId) {
        return jdbc.sql("""
                SELECT count(*) FROM melodies WHERE owner_id = :o AND state <> 'FAILED' AND created_at > :since
                """).param("o", userId).param("since", Timestamp.from(clock.instant().minus(Duration.ofHours(24))))
                .query(Long.class).single();
    }

    /** Windows line ends become plain ones; other control characters are dropped. */
    private static String clean(String text) {
        return text == null ? "" : text.replace("\r\n", "\n").replaceAll("[\\p{Cntrl}&&[^\n]]", " ").strip();
    }

    static Choices choices(ResultSet rs) throws SQLException {
        return new Choices(Choices.Mood.valueOf(rs.getString("mood")), Choices.Speed.valueOf(rs.getString("speed")),
                Choices.Style.valueOf(rs.getString("style")),
                Choices.Instrument.valueOf(rs.getString("instrument")),
                Choices.Maqam.valueOf(rs.getString("maqam")));
    }

    private MelodyView view(ResultSet rs) throws SQLException {
        return new MelodyView(rs.getObject("id", UUID.class), rs.getString("state"), rs.getString("error_code"),
                choices(rs), rs.getObject("clip_id", UUID.class), rs.getTimestamp("created_at").toInstant(),
                words(rs.getString("words")));
    }

    private List<List<Score.Timed>> words(String stored) {
        return stored == null ? null : json.readValue(stored, new TypeReference<>() {
        });
    }
}
