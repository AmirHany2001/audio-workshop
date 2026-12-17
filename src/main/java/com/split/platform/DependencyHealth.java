package com.split.platform;

import com.split.storage.StorageService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.stereotype.Component;

/**
 * Health of the things the app needs besides its database: ffmpeg, ffprobe and storage. A problem here is reported as
 * DEGRADED, a status that ranks below UP in the main health, so the main answer (which Render and the keep-alive
 * watch) still depends on the database only: a storage hiccup must not make the host restart the whole app.
 * The detail is read at /actuator/health/dependencies.
 */
final class DependencyHealth {

    static final Status DEGRADED = new Status("DEGRADED");

    private DependencyHealth() {
    }

    /** ffmpeg and ffprobe: checked once, the first time somebody asks, and remembered. */
    @Component("ffmpeg")
    static class Tools implements HealthIndicator {

        private final String ffmpeg;
        private final String ffprobe;
        private volatile Health cached;

        Tools(@Value("${app.ffmpeg.ffmpeg-path:ffmpeg}") String ffmpeg,
                @Value("${app.ffmpeg.ffprobe-path:ffprobe}") String ffprobe) {
            this.ffmpeg = ffmpeg;
            this.ffprobe = ffprobe;
        }

        @Override
        public Health health() {
            Health h = cached;
            if (h == null) {
                boolean ok = runs(ffmpeg) && runs(ffprobe);
                h = (ok ? Health.up() : Health.status(DEGRADED)).build();
                cached = h;
            }
            return h;
        }

        private static boolean runs(String binary) {
            try {
                Process p = new ProcessBuilder(binary, "-version").redirectErrorStream(true).start();
                p.getInputStream().transferTo(java.io.OutputStream.nullOutputStream());
                if (!p.waitFor(5, TimeUnit.SECONDS)) {
                    p.destroyForcibly();
                    return false;
                }
                return p.exitValue() == 0;
            } catch (Exception e) {
                return false;
            }
        }
    }

    /** Storage: one cheap call, remembered for 60 seconds (R2 counts every operation). */
    @Component("storage")
    static class Store implements HealthIndicator {

        private static final Logger log = LoggerFactory.getLogger(Store.class);
        private static final Duration KEEP = Duration.ofSeconds(60);

        private final StorageService storage;
        private final Clock clock;
        private volatile Health cached;
        private volatile Instant checkedAt = Instant.MIN;

        Store(StorageService storage, Clock clock) {
            this.storage = storage;
            this.clock = clock;
        }

        @Override
        public Health health() {
            Instant now = clock.instant();
            if (cached == null || now.isAfter(checkedAt.plus(KEEP))) {
                try {
                    storage.exists("health/probe");   // a missing key answers false: the call itself is the test
                    cached = Health.up().build();
                } catch (RuntimeException e) {
                    log.warn("storage_health_failed error={}", e.getClass().getSimpleName());
                    cached = Health.status(DEGRADED).build();
                }
                checkedAt = now;
            }
            return cached;
        }
    }
}
