package com.split.identity;

import com.split.platform.JobRunRecorder;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Finishes account deletions that were interrupted (server stopped, storage down). At startup and every 15 minutes. */
@Component
class AccountDeletionRecovery {

    /** A deletion younger than this is probably still running in another request. */
    static final Duration MIN_AGE = Duration.ofMinutes(10);

    private final AccountDeletionService deletions;
    private final JobRunRecorder recorder;
    private final boolean enabled;

    AccountDeletionRecovery(AccountDeletionService deletions, JobRunRecorder recorder,
            @Value("${app.sweep.enabled:true}") boolean enabled) {
        this.deletions = deletions;
        this.recorder = recorder;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    void atStartup() {
        run();
    }

    @Scheduled(initialDelayString = "PT15M", fixedDelayString = "PT15M")
    void periodic() {
        run();
    }

    private void run() {
        if (enabled) {
            recorder.run("ACCOUNT_DELETION_RECOVERY", () -> "finished=" + deletions.resumeInterrupted(MIN_AGE));
        }
    }
}
