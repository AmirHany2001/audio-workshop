package com.split.identity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Removes rows nobody needs any more, so the tables stay small: refresh tokens, e-mail tokens and finished outbox rows,
 * a week after they stopped mattering. It runs every 6 hours whenever the app is awake; a missed run is harmless
 * because the next one deletes everything that is old enough (free hosts sleep).
 */
@Component
class HousekeepingJob {

    private static final Logger log = LoggerFactory.getLogger(HousekeepingJob.class);

    private final JdbcClient jdbc;
    private final com.split.platform.JobRunRecorder recorder;

    HousekeepingJob(JdbcClient jdbc, com.split.platform.JobRunRecorder recorder) {
        this.jdbc = jdbc;
        this.recorder = recorder;
    }

    @Scheduled(initialDelayString = "PT2M", fixedDelayString = "PT6H")
    void scheduled() {
        recorder.run("HOUSEKEEPING", () -> "deleted=" + run());
    }

    /** @return how many rows were deleted */
    int run() {
        int refresh = jdbc.sql("DELETE FROM refresh_tokens WHERE expires_at < now() - interval '7 days'").update();
        int tokens = jdbc.sql("""
                DELETE FROM email_tokens
                 WHERE expires_at < now() - interval '7 days' OR used_at < now() - interval '7 days'
                """).update();
        int outbox = jdbc.sql("""
                DELETE FROM mail_outbox
                 WHERE status IN ('SENT','FAILED') AND created_at < now() - interval '7 days'
                """).update();
        // Suspensions that have run out are written down, so the admin list and the counts stay true.
        int lifted = jdbc.sql("""
                UPDATE users SET status = 'ACTIVE', suspended_until = NULL, updated_at = now()
                 WHERE status = 'SUSPENDED' AND suspended_until IS NOT NULL AND suspended_until <= now()
                """).update();
        if (lifted > 0) {
            log.info("Housekeeping lifted {} expired suspensions", lifted);
        }
        int total = refresh + tokens + outbox;
        if (total > 0) {
            log.info("Housekeeping removed {} refresh tokens, {} e-mail tokens, {} outbox rows", refresh, tokens, outbox);
        }
        return total;
    }
}
