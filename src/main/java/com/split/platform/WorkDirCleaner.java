package com.split.platform;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * At startup nothing of ours is running, so every file in the work folder is left over from a run that was killed
 * (an upload copy, a job's temporary folder). Remove them all, so a free host's small disk does not fill up.
 */
@Component
class WorkDirCleaner {

    private static final Logger log = LoggerFactory.getLogger(WorkDirCleaner.class);

    private final Path workDir;
    private final boolean enabled;

    WorkDirCleaner(@Value("${app.upload.work-dir}") String workDir, @Value("${app.sweep.enabled:true}") boolean enabled) {
        this.workDir = Path.of(workDir);
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    void atStartup() {
        if (enabled) {
            log.info("work_dir_cleaned removed={}", clean());
        }
    }

    /** @return how many entries were removed. Never throws: a failure is logged and startup goes on. */
    int clean() {
        if (!Files.isDirectory(workDir)) {
            return 0;
        }
        int removed = 0;
        try (Stream<Path> children = Files.list(workDir)) {
            for (Path child : (Iterable<Path>) children::iterator) {
                removed += delete(child);
            }
        } catch (IOException e) {
            log.warn("work_dir_clean_failed", e);
        }
        return removed;
    }

    private static int delete(Path root) {
        int count = 0;
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk.sorted(Comparator.reverseOrder())::iterator) {
                if (p.toFile().delete() && p.equals(root)) {
                    count = 1;
                }
            }
        } catch (IOException e) {
            log.warn("work_dir_entry_not_removed", e);
        }
        return count;
    }
}
