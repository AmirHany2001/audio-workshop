package com.split.editing;

import com.split.storage.StorageException;
import com.split.storage.StorageNotFoundException;
import com.split.storage.StorageService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Runs one claimed job from start to finish. It is NOT transactional on purpose: the engine may run for minutes, and a
 * transaction (a database connection) held that long would starve the pool. Every database step is a short call on
 * {@link JobStateWriter}.
 */
@Component
public class EditJobHandler {

    private static final Logger log = LoggerFactory.getLogger(EditJobHandler.class);

    private final JobStateWriter writer;
    private final StorageService storage;
    private final EditEngine engine;
    private final WorkerIdentity worker;
    private final Path workRoot;
    private final ApplicationEventPublisher events;

    EditJobHandler(JobStateWriter writer, StorageService storage, EditEngine engine, WorkerIdentity worker,
            ApplicationEventPublisher events, @Value("${app.upload.work-dir}") String workDir) {
        this.events = events;
        this.writer = writer;
        this.storage = storage;
        this.engine = engine;
        this.worker = worker;
        this.workRoot = Path.of(workDir);
    }

    /** Never throws: whatever goes wrong ends the job FAILED (or, if recovery took it, is discarded). */
    public void run(JobQueue.ClaimedJob job) {
        long startedNs = System.nanoTime();
        MDC.put("jobId", String.valueOf(job.jobId()));
        MDC.put("clipId", job.clipId().toString());
        Path dir = null;
        String outputKey = null;
        try {
            Files.createDirectories(workRoot);
            dir = Files.createTempDirectory(workRoot, "job-" + job.jobId() + "-");
            JobStateWriter.MergeInput merge = writer.mergeInputOf(job.clipId(), job.jobId());
            String sourceKey = null;   // stays null for a merge: its inputs are other clips' files and are never deleted
            EditEngine.EngineResult result;
            if (merge != null) {
                if (merge.keys().stream().anyMatch(java.util.Objects::isNull)) {
                    finishFailed(job, "SOURCE_MISSING", "A clip to merge has no file");
                    return;
                }
                List<Path> files = new ArrayList<>();
                for (int i = 0; i < merge.keys().size(); i++) {
                    Path file = dir.resolve("in-" + i + ".mp3");
                    try (InputStream in = storage.open(merge.keys().get(i))) {
                        Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
                    }
                    files.add(file);
                }
                result = merge.mix() ? engine.mix(files, merge.gains(), merge.startsMs(), dir)
                        : engine.merge(files, dir, merge.crossfadeMs());
            } else {
                JobStateWriter.JobInput input = writer.inputOf(job.clipId());
                sourceKey = input == null ? null : input.sourceKey();
                if (sourceKey == null) {
                    finishFailed(job, "SOURCE_MISSING", "The clip has no source");
                    return;
                }
                Path source = dir.resolve("source");
                try (InputStream in = storage.open(sourceKey)) {
                    Files.copy(in, source, StandardCopyOption.REPLACE_EXISTING);
                }
                result = engine.render(source, dir, new EditPlan(input.ops(), input.sourceIsStandardMp3()));   // no transaction, no connection
            }

            if (result.sizeBytes() > writer.maxOutputBytes()) {
                throw new EngineException("OUTPUT_TOO_LARGE", "The result is larger than the allowed size");
            }
            outputKey = "out/" + UUID.randomUUID();
            storage.put(outputKey, result.output(), result.contentType());
            if (writer.complete(job, worker.id(), outputKey, result.sizeBytes(), result.durationMs())) {
                log.info("job_done attempt={} durationMs={}", job.attempt(), (System.nanoTime() - startedNs) / 1_000_000);
                if (sourceKey != null && deleteQuietly(sourceKey)) {
                    clearSourceKeyQuietly(job, sourceKey);
                }   // otherwise the key stays on the clip and the sweep deletes the object later
            } else {
                log.warn("job_completion_fenced attempt={}: another run owns the job, the result is discarded",
                        job.attempt());
                deleteQuietly(outputKey);
            }
        } catch (EngineException e) {
            discardOutput(outputKey);
            finishFailed(job, e.code(), e.getMessage());
        } catch (StorageNotFoundException e) {
            discardOutput(outputKey);
            finishFailed(job, "SOURCE_MISSING", "The source file is not in storage");
        } catch (StorageException e) {
            log.warn("job_storage_error", e);
            discardOutput(outputKey);
            finishFailed(job, "STORAGE_ERROR", "Storage failed");
        } catch (Exception e) {
            log.error("job_unexpected_error", e);
            discardOutput(outputKey);
            finishFailed(job, "JOB_ERROR", e.getClass().getSimpleName());
        } finally {
            deleteDirectory(dir);
            MDC.remove("jobId");
            MDC.remove("clipId");
        }
    }

    private void finishFailed(JobQueue.ClaimedJob job, String code, String message) {
        try {
            JobStateWriter.FailResult result = writer.fail(job, worker.id(), code, message);
            switch (result.outcome()) {
                case RETRY -> {
                    log.warn("job_retry_scheduled code={} attempt={} at={}", code, job.attempt(), result.runAfter());
                    events.publishEvent(new JobRescheduled(result.runAfter()));
                }
                case FAILED -> log.warn("job_failed code={} attempt={}", code, job.attempt());
                case FENCED -> log.warn("job_failure_fenced code={}: another run owns the job", code);
            }
        } catch (RuntimeException e) {
            log.error("job_failure_not_recorded", e);   // the job stays PROCESSING; recovery (S1-21) handles it
        }
    }

    private void discardOutput(String key) {
        if (key != null) {
            deleteQuietly(key);
        }
    }

    private boolean deleteQuietly(String key) {
        try {
            storage.delete(key);
            return true;
        } catch (RuntimeException e) {
            log.warn("storage_delete_failed key={}", key, e);
            return false;
        }
    }

    private void clearSourceKeyQuietly(JobQueue.ClaimedJob job, String key) {
        try {
            writer.clearSourceKey(job.clipId(), key);
        } catch (RuntimeException e) {
            log.warn("source_key_not_cleared jobId={}", job.jobId(), e);   // the sweep finds it again and does nothing harmful
        }
    }

    private static void deleteDirectory(Path dir) {
        if (dir == null) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            log.warn("work_dir_cleanup_failed dir={}", dir, e);
        }
    }
}
