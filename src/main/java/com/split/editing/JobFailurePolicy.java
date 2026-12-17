package com.split.editing;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Decides what a failure means: give up now, or try again later and how much later. Pure: no database, no clock.
 * <ul>
 *   <li>PERMANENT: trying again cannot help (a damaged file, a wrong result). FAILED at once.</li>
 *   <li>TIMEOUT: it was too slow; one more try at most (the file will probably be too slow again).</li>
 *   <li>everything else is treated as TRANSIENT, including a code nobody has classified yet: a retry costs little,
 *       a wrongly final failure costs the user's work.</li>
 * </ul>
 */
@Component
public class JobFailurePolicy {

    /** Trying again cannot change the outcome. */
    static final Set<String> PERMANENT = Set.of("EDIT_FAILED", "OUTPUT_INVALID", "OUTPUT_TOO_LARGE", "SOURCE_MISSING");

    /** What to do with one failure. {@code delay} is only meaningful when {@code retry} is true. */
    public record Decision(boolean retry, Duration delay) {
        static Decision giveUp() {
            return new Decision(false, Duration.ZERO);
        }
    }

    private final List<Duration> delays;
    private final int timeoutMaxAttempts;

    JobFailurePolicy(@Value("${app.jobs.retry-delays:PT30S,PT2M,PT10M}") String retryDelays,
            @Value("${app.jobs.timeout-max-attempts:2}") int timeoutMaxAttempts) {
        List<Duration> parsed = new ArrayList<>();
        for (String part : retryDelays.split(",")) {
            parsed.add(Duration.parse(part.trim()));
        }
        if (parsed.isEmpty()) {
            throw new IllegalArgumentException("app.jobs.retry-delays must not be empty");
        }
        this.delays = List.copyOf(parsed);
        this.timeoutMaxAttempts = timeoutMaxAttempts;
    }

    /**
     * @param attempt     the attempt that just failed, counting from 1
     * @param maxAttempts the job's limit (edit_jobs.max_attempts)
     */
    public Decision decide(String code, int attempt, int maxAttempts) {
        if (PERMANENT.contains(code)) {
            return Decision.giveUp();
        }
        int limit = "EDIT_TIMEOUT".equals(code) ? Math.min(maxAttempts, timeoutMaxAttempts) : maxAttempts;
        if (attempt >= limit) {
            return Decision.giveUp();
        }
        // The first retry waits delays[0], the second delays[1] ...; past the end the last delay is reused.
        Duration delay = delays.get(Math.min(attempt, delays.size()) - 1);
        return new Decision(true, delay);
    }
}
