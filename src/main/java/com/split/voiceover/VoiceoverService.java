package com.split.voiceover;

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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Accepting and listing voiceovers. The limit counts characters, because the service's cost grows with them. */
@Service
public class VoiceoverService {

    private static final Logger log = LoggerFactory.getLogger(VoiceoverService.class);

    /** The longest single text, however high an account's daily number is: about eleven minutes of speech. */
    private static final int MAX_TEXT = 10_000;

    private final JdbcClient jdbc;
    private final SpeechService speech;
    private final ClipStems clips;
    private final UserRepository users;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final int dailyChars;
    private final TransactionTemplate transaction;
    private final int previewChars;
    private final int previewsPerDay;
    private final String previewModel;

    VoiceoverService(JdbcClient jdbc, SpeechService speech, ClipStems clips, UserRepository users,
            ApplicationEventPublisher events, Clock clock, @Value("${app.voiceover.daily-chars}") int dailyChars,
            TransactionTemplate transaction, @Value("${app.voiceover.preview-chars}") int previewChars,
            @Value("${app.voiceover.preview-daily}") int previewsPerDay,
            @Value("${app.voiceover.preview-model}") String previewModel) {
        this.jdbc = jdbc;
        this.speech = speech;
        this.clips = clips;
        this.users = users;
        this.events = events;
        this.clock = clock;
        this.dailyChars = dailyChars;
        this.transaction = transaction;
        this.previewChars = previewChars;
        this.previewsPerDay = previewsPerDay;
        this.previewModel = previewModel;
    }

    public record Overview(boolean available, int remainingChars, int maxChars, int previewsLeft,
            List<VoiceoverView> items) {
    }

    @Transactional
    public VoiceoverView start(Long userId, String text, Voice voice) {
        if (!speech.isConfigured()) {
            throw new ApiException(VoiceoverErrorCode.VOICEOVER_UNAVAILABLE);
        }
        String script = clean(text);
        int chars = script.codePointCount(0, script.length());
        if (chars == 0 || chars > MAX_TEXT) {
            throw new ApiException(VoiceoverErrorCode.VOICEOVER_TEXT_INVALID);
        }
        // the same lock as an upload: two requests of one person cannot both count and both pass
        users.lockById(userId).orElseThrow(() -> new IllegalArgumentException("No such user " + userId));
        clips.requireFreeSlot(userId);
        boolean active = jdbc.sql("SELECT count(*) FROM voiceovers WHERE owner_id = :o AND state IN ('QUEUED','RUNNING')")
                .param("o", userId).query(Long.class).single() > 0;
        if (active) {
            throw new ApiException(VoiceoverErrorCode.VOICEOVER_ACTIVE);
        }
        if (usedToday(userId) + chars > dailyLimitOf(userId)) {
            throw new ApiException(VoiceoverErrorCode.VOICEOVER_DAILY_LIMIT);
        }
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO voiceovers (id, owner_id, voice, script, chars, state, created_at)
                VALUES (:id, :o, :v, :s, :n, 'QUEUED', :now)
                """).param("id", id).param("o", userId).param("v", voice.name()).param("s", script)
                .param("n", chars).param("now", Timestamp.from(clock.instant())).update();
        events.publishEvent(new VoiceoverQueued(id));
        return new VoiceoverView(id, "QUEUED", null, chars, voice.name(), null, clock.instant());
    }

    @Transactional(readOnly = true)
    public Overview overview(Long userId) {
        List<VoiceoverView> items = jdbc.sql("""
                SELECT id, state, error_code, chars, voice, clip_id, created_at FROM voiceovers
                WHERE owner_id = :o ORDER BY created_at DESC LIMIT 5
                """).param("o", userId).query((rs, n) -> view(rs)).list();
        long daily = dailyLimitOf(userId);
        return new Overview(speech.isConfigured(), (int) Math.max(0, daily - usedToday(userId)),
                (int) Math.min(MAX_TEXT, daily), (int) Math.max(0, previewsPerDay - previewsToday(userId)), items);
    }

    /**
     * The first words of the text in one voice, as a WAV file. It does not cost the person characters, but it does cost
     * one request to the service, so samples are counted too, and only the preview model is used for them. No
     * transaction is open while the service works; a sample that failed is not counted.
     */
    public byte[] preview(Long userId, String text, Voice voice) {
        if (!speech.isConfigured()) {
            throw new ApiException(VoiceoverErrorCode.VOICEOVER_UNAVAILABLE);
        }
        String sample = firstWords(clean(text), previewChars);
        if (sample.isEmpty()) {
            throw new ApiException(VoiceoverErrorCode.VOICEOVER_TEXT_INVALID);
        }
        UUID id = UUID.randomUUID();
        transaction.executeWithoutResult(status -> {
            users.lockById(userId).orElseThrow(() -> new IllegalArgumentException("No such user " + userId));
            // an account the admin switched off hears no samples either
            if (dailyLimitOf(userId) == 0 || previewsToday(userId) >= previewsPerDay) {
                throw new ApiException(VoiceoverErrorCode.VOICEOVER_PREVIEW_LIMIT);
            }
            jdbc.sql("DELETE FROM voiceover_previews WHERE owner_id = :o AND created_at <= :since")
                    .param("o", userId).param("since", since()).update();
            jdbc.sql("INSERT INTO voiceover_previews (id, owner_id, created_at) VALUES (:id, :o, :now)")
                    .param("id", id).param("o", userId).param("now", Timestamp.from(clock.instant())).update();
        });
        try {
            return Wav.of(speech.synthesize(previewModel, voice, sample));
        } catch (SpeechService.SpeechException e) {
            log.warn("voiceover_preview_failed reason={}", e.getMessage());
            jdbc.sql("DELETE FROM voiceover_previews WHERE id = :id").param("id", id).update();
            throw new ApiException(VoiceoverErrorCode.VOICEOVER_PREVIEW_FAILED);
        }
    }

    /** Whole words up to {@code max} characters; a single longer word is cut. */
    static String firstWords(String text, int max) {
        if (text.codePointCount(0, text.length()) <= max) {
            return text;
        }
        int end = text.offsetByCodePoints(0, max);
        int space = end;
        while (space > 0 && !Character.isWhitespace(text.charAt(space))) {
            space--;
        }
        return text.substring(0, space > 0 ? space : end).strip();
    }

    private long previewsToday(Long userId) {
        return jdbc.sql("SELECT count(*) FROM voiceover_previews WHERE owner_id = :o AND created_at > :since")
                .param("o", userId).param("since", since()).query(Long.class).single();
    }

    private Timestamp since() {
        return Timestamp.from(clock.instant().minus(Duration.ofHours(24)));
    }

    /** The account's own number (set by the admin), else the default. */
    private long dailyLimitOf(Long userId) {
        return jdbc.sql("SELECT COALESCE(daily_chars_override, :d) FROM users WHERE id = :o")
                .param("d", dailyChars).param("o", userId).query(Long.class).single();
    }

    /** A failed one does not count: the person got nothing for it. */
    private long usedToday(Long userId) {
        return jdbc.sql("""
                SELECT COALESCE(sum(chars), 0) FROM voiceovers
                WHERE owner_id = :o AND state <> 'FAILED' AND created_at > :since
                """).param("o", userId).param("since", since())
                .query(Long.class).single();
    }

    /** Windows line ends become plain ones; other control characters are dropped. */
    static String clean(String text) {
        return text == null ? "" : text.replace("\r\n", "\n").replaceAll("[\\p{Cntrl}&&[^\n]]", " ").strip();
    }

    private static VoiceoverView view(ResultSet rs) throws SQLException {
        return new VoiceoverView(rs.getObject("id", UUID.class), rs.getString("state"), rs.getString("error_code"),
                rs.getInt("chars"), rs.getString("voice"), rs.getObject("clip_id", UUID.class),
                rs.getTimestamp("created_at").toInstant());
    }
}
