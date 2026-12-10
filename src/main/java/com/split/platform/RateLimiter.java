package com.split.platform;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.split.config.AppProperties;
import java.time.Clock;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Token bucket per key (for example "login:203.0.113.7"). A bucket holds up to authPerMinute tokens and refills
 * continuously over one minute; each request takes one token. The state is in memory: it is lost on restart and not
 * shared between instances (accepted, we run one instance). The cache is bounded, so random keys cannot fill the heap.
 */
@Component
public class RateLimiter {

    private static final int MAX_KEYS = 50_000;
    private static final long MINUTE_MILLIS = 60_000L;

    private final Clock clock;
    private final int perClientCapacity;
    private final int globalCapacity;
    private final Cache<String, Bucket> buckets = Caffeine.newBuilder()
            .maximumSize(MAX_KEYS)
            .expireAfterAccess(Duration.ofMinutes(5))   // an idle bucket would be full again, so dropping it is safe
            .build();

    RateLimiter(Clock clock, AppProperties properties) {
        this.clock = clock;
        this.perClientCapacity = properties.rateLimit().authPerMinute();
        this.globalCapacity = properties.rateLimit().globalAuthPerMinute();
    }

    /** One client address on one endpoint group. 0 if the request may go on; otherwise the seconds to wait. */
    public long tryAcquireForClient(String group, String clientAddress) {
        return tryAcquire(group + ":" + clientAddress, perClientCapacity);
    }

    /** All clients together on one endpoint group. Same return value. */
    public long tryAcquireGlobal(String group) {
        return tryAcquire("global:" + group, globalCapacity);
    }

    private long tryAcquire(String key, int capacity) {
        Bucket bucket = buckets.get(key, k -> new Bucket(capacity, clock.millis()));
        return bucket.tryTake(clock.millis(), capacity);
    }

    private static final class Bucket {
        private double tokens;
        private long lastRefill;

        Bucket(int capacity, long now) {
            this.tokens = capacity;
            this.lastRefill = now;
        }

        synchronized long tryTake(long now, int capacity) {
            double perMillis = (double) capacity / MINUTE_MILLIS;
            tokens = Math.min(capacity, tokens + (now - lastRefill) * perMillis);
            lastRefill = now;
            if (tokens >= 1) {
                tokens -= 1;
                return 0;
            }
            return Math.max(1, (long) Math.ceil((1 - tokens) / perMillis / 1000.0));
        }
    }
}
