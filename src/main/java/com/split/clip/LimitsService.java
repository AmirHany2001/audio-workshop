package com.split.clip;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import com.github.benmanes.caffeine.cache.Ticker;
import com.split.config.AppProperties;
import com.split.user.User;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Reads the limits from the app_settings table. The values are cached for app.limits.cache-seconds (15 s), so an
 * admin change shows up within that time and a busy upload path does not query the table every time. The effective
 * limits of one account are the defaults, except where the account has its own override.
 */
@Component
class LimitsService {

    private static final String KEY = "all";

    private final LoadingCache<String, Limits> cache;

    @Autowired   // two constructors: Spring must be told which one to use
    LimitsService(JdbcClient jdbc, AppProperties properties) {
        this(jdbc, Duration.ofSeconds(properties.limits().cacheSeconds()), Ticker.systemTicker());
    }

    /** The ticker is a parameter so a test can move time forward without sleeping. Zero duration means no cache. */
    LimitsService(JdbcClient jdbc, Duration cacheFor, Ticker ticker) {
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(cacheFor)
                .ticker(ticker)
                .build(key -> load(jdbc));
    }

    /** The defaults for every account. */
    Limits defaults() {
        return cache.get(KEY);
    }

    /** What this account may use: its own override where set, else the default. */
    EffectiveLimits forUser(User user) {
        Limits defaults = defaults();
        long maxClips = user.getMaxClipsOverride() != null ? user.getMaxClipsOverride() : defaults.maxClipsPerUser();
        long maxBytes = user.getMaxBytesOverride() != null ? user.getMaxBytesOverride() : defaults.maxBytesPerUser();
        return new EffectiveLimits(maxClips, maxBytes, defaults.maxOutputBytes());
    }

    private static Limits load(JdbcClient jdbc) {
        Map<String, String> settings = jdbc.sql("SELECT key, value FROM app_settings")
                .query((rs, row) -> Map.entry(rs.getString("key"), rs.getString("value")))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return new Limits(
                number(settings, "max_clips_per_user"),
                number(settings, "max_bytes_per_user"),
                number(settings, "max_output_bytes"),
                number(settings, "max_upload_bytes"),
                number(settings, "max_upload_seconds"));
    }

    /** A missing or broken limit stops the feature (fail closed) instead of silently meaning "no limit". */
    private static long number(Map<String, String> settings, String key) {
        String value = settings.get(key);
        try {
            long parsed = Long.parseLong(value);
            if (parsed <= 0) {
                throw new NumberFormatException();
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new IllegalStateException("app_settings." + key + " is missing or not a positive number");
        }
    }
}
