package com.split.melody;

import com.split.clip.ClipStems;
import com.split.platform.ApiException;
import com.split.platform.ProcessExecutor;
import com.split.storage.StorageService;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Makes one melody at a time on its own thread: ask the composer for the notes, play them, keep the MP3 as a clip.
 * After a restart, what was unfinished is started again; the attempt number stops an older instance, still alive during
 * a deploy, from finishing the same row twice.
 */
@Component
class MelodyRunner {

    private static final Logger log = LoggerFactory.getLogger(MelodyRunner.class);
    private static final int MAX_ATTEMPTS = 3;
    private static final String MP3 = "audio/mpeg";

    private final JdbcClient jdbc;
    private final Composer composer;
    private final ClipStems clips;
    private final StorageService storage;
    private final ProcessExecutor processes;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final boolean auto;
    private final JsonMapper json;
    private final List<String> models;
    private final String ffmpegPath;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "melody");
        thread.setDaemon(true);
        return thread;
    });

    MelodyRunner(JdbcClient jdbc, Composer composer, ClipStems clips, StorageService storage,
            ProcessExecutor processes, TransactionTemplate transaction, Clock clock, JsonMapper json,
            @Value("${app.melody.auto-run:true}") boolean auto, @Value("${app.melody.models}") List<String> models,
            @Value("${app.ffmpeg.ffmpeg-path:ffmpeg}") String ffmpegPath) {
        this.jdbc = jdbc;
        this.composer = composer;
        this.clips = clips;
        this.storage = storage;
        this.processes = processes;
        this.transaction = transaction;
        this.clock = clock;
        this.auto = auto;
        this.json = json;
        this.models = models;
        this.ffmpegPath = ffmpegPath;
    }

    @TransactionalEventListener
    void onQueued(MelodyQueued event) {
        if (auto) {
            executor.execute(() -> process(event.id()));
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    void resume() {
        if (auto) {
            jdbc.sql("SELECT id FROM melodies WHERE state IN ('QUEUED','RUNNING') ORDER BY created_at")
                    .query(UUID.class).list().forEach(id -> executor.execute(() -> process(id)));
        }
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }

    private record Job(Long ownerId, String lyrics, Choices choices, int attempt) {
    }

    void process(UUID id) {
        Job job = claim(id);
        if (job == null) {
            return;
        }
        if (job.attempt() > MAX_ATTEMPTS) {
            fail(id, job.attempt(), "SERVICE_ERROR");
            return;
        }
        Path folder = null;
        try {
            Score score = compose(job);
            byte[] pcm = MelodyRenderer.render(score);
            folder = Files.createTempDirectory("melody-");
            Path raw = Files.write(folder.resolve("melody.pcm"), pcm);
            int durationMs = (int) (pcm.length * 500L / MelodyRenderer.RATE);
            keep(id, job, score, encode(folder, raw), durationMs);
        } catch (Composer.ComposerException e) {
            log.warn("melody_failed id={} reason={}", id, e.getMessage());
            fail(id, job.attempt(), e.limitReached() ? "SERVICE_LIMIT" : "SERVICE_ERROR");
        } catch (ApiException e) {
            fail(id, job.attempt(), e.getErrorCode().code());
        } catch (IOException | RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                return;   // the application is stopping: the row stays and the next start takes it
            }
            log.warn("melody_crashed id={}", id, e);
            fail(id, job.attempt(), "SERVICE_ERROR");
        } finally {
            delete(folder);
        }
    }

    private Job claim(UUID id) {
        return jdbc.sql("""
                UPDATE melodies SET state = 'RUNNING', attempt = attempt + 1
                WHERE id = :id AND state IN ('QUEUED','RUNNING')
                RETURNING owner_id, lyrics, mood, speed, style, instrument, maqam, attempt
                """).param("id", id)
                .query((rs, n) -> new Job(rs.getLong("owner_id"), rs.getString("lyrics"), MelodyService.choices(rs),
                        rs.getInt("attempt")))
                .optional().orElse(null);
    }

    /** The models in order: the next one is tried when one is out of quota or answers something unusable. */
    private Score compose(Job job) {
        Composer.ComposerException last = null;
        for (String model : models) {
            try {
                return composer.compose(model, job.lyrics(), job.choices());
            } catch (Composer.ComposerException e) {
                log.warn("melody_model_failed model={} reason={}", model, e.getMessage());
                last = e;
            }
        }
        throw last;
    }

    private Path encode(Path folder, Path raw) {
        Path mp3 = folder.resolve("melody.mp3");
        var result = processes.run(List.of(ffmpegPath, "-nostdin", "-v", "error", "-f", "s16le", "-ar",
                String.valueOf(MelodyRenderer.RATE), "-ac", "1", "-i", raw.toString(), "-c:a", "libmp3lame", "-b:a",
                "128k", "-y", mp3.toString()), folder, Duration.ofMinutes(5), 0);
        if (!result.succeeded()) {
            throw new IllegalStateException("ffmpeg could not encode the melody");
        }
        return mp3;
    }

    private void keep(UUID id, Job job, Score score, Path mp3, int durationMs) throws IOException {
        Choices used = score.choices();
        String words = json.writeValueAsString(score.timeline());
        String key = "out/" + UUID.randomUUID();
        long size = Files.size(mp3);
        storage.put(key, mp3, MP3);
        boolean kept = false;
        try {
            kept = Boolean.TRUE.equals(transaction.execute(status -> {
                int mine = jdbc.sql("""
                        UPDATE melodies SET state = 'DONE', lyrics = NULL, finished_at = :now, mood = :mood,
                                            speed = :speed, style = :style, instrument = :instrument, maqam = :maqam
                        WHERE id = :id AND state = 'RUNNING' AND attempt = :a
                        """).param("now", Timestamp.from(clock.instant())).param("mood", used.mood().name())
                        .param("speed", used.speed().name()).param("style", used.style().name())
                        .param("instrument", used.instrument().name()).param("maqam", used.maqam().name())
                        .param("id", id).param("a", job.attempt()).update();
                if (mine != 1) {
                    return false;
                }
                UUID clip = clips.keep(job.ownerId(), null, title(job.lyrics()), key, size, durationMs);
                jdbc.sql("UPDATE melodies SET clip_id = :c, words = :w WHERE id = :id").param("c", clip)
                        .param("w", words).param("id", id).update();
                return true;
            }));
        } finally {
            if (!kept) {
                storage.delete(key);
            }
        }
    }

    /** A note sign and the first words, so the clip can be recognised in the list. */
    private static String title(String lyrics) {
        String line = lyrics.replaceAll("\\s+", " ").strip();
        if (line.codePointCount(0, line.length()) > 40) {
            line = line.substring(0, line.offsetByCodePoints(0, 40)).strip() + "…";
        }
        return "♪ " + line;
    }

    private void fail(UUID id, int attempt, String code) {
        jdbc.sql("""
                UPDATE melodies SET state = 'FAILED', error_code = :code, lyrics = NULL, finished_at = :now
                WHERE id = :id AND state = 'RUNNING' AND attempt = :a
                """).param("code", code).param("now", Timestamp.from(clock.instant())).param("id", id)
                .param("a", attempt).update();
    }
    private static void delete(Path folder) {
        if (folder == null) {
            return;
        }
        try (Stream<Path> files = Files.walk(folder)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
        } catch (IOException | UncheckedIOException e) {
            log.warn("melody_temp_not_deleted", e);
        }
    }
}
