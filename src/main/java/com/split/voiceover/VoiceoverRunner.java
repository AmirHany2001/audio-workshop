package com.split.voiceover;

import com.split.clip.ClipStems;
import com.split.platform.ApiException;
import com.split.platform.ProcessExecutor;
import com.split.storage.StorageService;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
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

/**
 * Makes one voiceover at a time on its own thread: the calls take minutes and must not hold a request, a transaction
 * or the shared scheduler. After a restart, what was unfinished is started again; the attempt number stops an older
 * instance, still alive during a deploy, from finishing the same row twice.
 */
@Component
class VoiceoverRunner {

    private static final Logger log = LoggerFactory.getLogger(VoiceoverRunner.class);
    private static final int BYTES_PER_SECOND = 24_000 * 2;
    private static final int PAUSE_BYTES = BYTES_PER_SECOND * 3 / 10;
    /** Far slower than any real speech is faster than: less audio than this means the text was cut off. */
    private static final int MOST_CHARS_PER_SECOND = 40;
    private static final int MAX_ATTEMPTS = 3;
    private static final String MP3 = "audio/mpeg";

    private final JdbcClient jdbc;
    private final SpeechService speech;
    private final ClipStems clips;
    private final StorageService storage;
    private final ProcessExecutor processes;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final boolean auto;
    private final List<String> models;
    private final Duration minInterval;
    private final int chunkChars;
    private final String ffmpegPath;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "voiceover");
        thread.setDaemon(true);
        return thread;
    });
    /** Only the voiceover thread touches it. */
    private long nextCallAt = System.nanoTime();

    VoiceoverRunner(JdbcClient jdbc, SpeechService speech, ClipStems clips, StorageService storage,
            ProcessExecutor processes, TransactionTemplate transaction, Clock clock,
            @Value("${app.voiceover.auto-run:true}") boolean auto,
            @Value("${app.voiceover.models}") List<String> models,
            @Value("${app.voiceover.min-interval}") Duration minInterval,
            @Value("${app.voiceover.chunk-chars}") int chunkChars,
            @Value("${app.ffmpeg.ffmpeg-path:ffmpeg}") String ffmpegPath) {
        this.jdbc = jdbc;
        this.speech = speech;
        this.clips = clips;
        this.storage = storage;
        this.processes = processes;
        this.transaction = transaction;
        this.clock = clock;
        this.auto = auto;
        this.models = models;
        this.minInterval = minInterval;
        this.chunkChars = chunkChars;
        this.ffmpegPath = ffmpegPath;
    }

    @TransactionalEventListener
    void onQueued(VoiceoverQueued event) {
        if (auto) {
            executor.execute(() -> process(event.id()));
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    void resume() {
        if (auto) {
            jdbc.sql("SELECT id FROM voiceovers WHERE state IN ('QUEUED','RUNNING') ORDER BY created_at")
                    .query(UUID.class).list().forEach(id -> executor.execute(() -> process(id)));
        }
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }

    private record Job(Long ownerId, Voice voice, String script, int attempt) {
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
            folder = Files.createTempDirectory("voiceover-");
            Path raw = folder.resolve("speech.pcm");
            int durationMs = speak(job, raw);
            Path mp3 = encode(folder, raw);
            keep(id, job, mp3, durationMs);
        } catch (SpeechService.SpeechException e) {
            log.warn("voiceover_failed id={} reason={}", id, e.getMessage());
            fail(id, job.attempt(), e.limitReached() ? "SERVICE_LIMIT" : "SERVICE_ERROR");
        } catch (ApiException e) {
            fail(id, job.attempt(), e.getErrorCode().code());
        } catch (IOException | RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                return;   // the application is stopping: the row stays and the next start takes it
            }
            log.warn("voiceover_crashed id={}", id, e);
            fail(id, job.attempt(), "SERVICE_ERROR");
        } finally {
            delete(folder);
        }
    }

    private Job claim(UUID id) {
        return jdbc.sql("""
                UPDATE voiceovers SET state = 'RUNNING', attempt = attempt + 1
                WHERE id = :id AND state IN ('QUEUED','RUNNING') RETURNING owner_id, voice, script, attempt
                """).param("id", id)
                .query((rs, n) -> new Job(rs.getLong(1), Voice.valueOf(rs.getString(2)), rs.getString(3), rs.getInt(4)))
                .optional().orElse(null);
    }

    /** Writes the speech of the whole text to one raw file and answers how long it is. */
    private int speak(Job job, Path raw) throws IOException {
        List<String> pieces = ScriptChunks.split(job.script(), chunkChars);
        List<String> usable = new ArrayList<>(models);
        long total = 0;
        try (OutputStream out = Files.newOutputStream(raw)) {
            for (int i = 0; i < pieces.size(); i++) {
                String piece = pieces.get(i);
                byte[] audio = synthesize(usable, job.voice(), piece);
                if (audio.length < (long) piece.length() * BYTES_PER_SECOND / MOST_CHARS_PER_SECOND) {
                    throw new SpeechService.SpeechException("The audio is too short for its text", false);
                }
                if (i > 0) {
                    out.write(new byte[PAUSE_BYTES]);
                    total += PAUSE_BYTES;
                }
                out.write(audio);
                total += audio.length;
            }
        }
        return (int) (total * 1000 / BYTES_PER_SECOND);
    }

    /** The first model that still has quota; a model that refused is not asked again for this text. */
    private byte[] synthesize(List<String> usable, Voice voice, String text) {
        while (true) {
            pace();
            try {
                return speech.synthesize(usable.getFirst(), voice, text);
            } catch (SpeechService.SpeechException e) {
                if (!e.limitReached() || usable.size() == 1) {
                    throw e;
                }
                usable.removeFirst();
            }
        }
    }

    /** The free tier allows only a few requests a minute. */
    private void pace() {
        long wait = nextCallAt - System.nanoTime();
        if (wait > 0) {
            try {
                Thread.sleep(Duration.ofNanos(wait));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Stopped while waiting");
            }
        }
        nextCallAt = System.nanoTime() + minInterval.toNanos();
    }

    private Path encode(Path folder, Path raw) {
        Path mp3 = folder.resolve("speech.mp3");
        var result = processes.run(List.of(ffmpegPath, "-nostdin", "-v", "error", "-f", "s16le", "-ar", "24000",
                "-ac", "1", "-i", raw.toString(), "-c:a", "libmp3lame", "-b:a", "128k", "-y", mp3.toString()),
                folder, Duration.ofMinutes(5), 0);
        if (!result.succeeded()) {
            throw new IllegalStateException("ffmpeg could not encode the speech");
        }
        return mp3;
    }

    private void keep(UUID id, Job job, Path mp3, int durationMs) throws IOException {
        String key = "out/" + UUID.randomUUID();
        long size = Files.size(mp3);
        storage.put(key, mp3, MP3);
        boolean kept = false;
        try {
            kept = Boolean.TRUE.equals(transaction.execute(status -> {
                int mine = jdbc.sql("""
                        UPDATE voiceovers SET state = 'DONE', script = NULL, finished_at = :now
                        WHERE id = :id AND state = 'RUNNING' AND attempt = :a
                        """).param("now", Timestamp.from(clock.instant())).param("id", id)
                        .param("a", job.attempt()).update();
                if (mine != 1) {
                    return false;
                }
                UUID clip = clips.keep(job.ownerId(), null, title(job.script()), key, size, durationMs);
                jdbc.sql("UPDATE voiceovers SET clip_id = :c WHERE id = :id").param("c", clip).param("id", id).update();
                return true;
            }));
        } finally {
            if (!kept) {
                storage.delete(key);
            }
        }
    }

    /** The first words of the text, so the clip can be recognised in the list. */
    static String title(String script) {
        String line = script.replaceAll("\\s+", " ").strip();
        if (line.codePointCount(0, line.length()) <= 40) {
            return line;
        }
        return line.substring(0, line.offsetByCodePoints(0, 40)).strip() + "…";
    }

    private void fail(UUID id, int attempt, String code) {
        jdbc.sql("""
                UPDATE voiceovers SET state = 'FAILED', error_code = :code, script = NULL, finished_at = :now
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
            log.warn("voiceover_temp_not_deleted", e);
        }
    }
}
