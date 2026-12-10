package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.benmanes.caffeine.cache.Ticker;
import com.split.support.PostgresTestConfig;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(PostgresTestConfig.class)
class LimitsServiceTest {

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        ClipTestSupport.clean(jdbc);
    }

    @Test
    void thereIsNoOldValueWithinTheCacheTimeAndANewOneAfterIt() {
        AtomicLong nanos = new AtomicLong();
        Ticker clock = nanos::get;
        LimitsService service = new LimitsService(jdbc, Duration.ofSeconds(15), clock);

        assertThat(service.defaults().maxClipsPerUser()).isEqualTo(10);
        ClipTestSupport.setting(jdbc, "max_clips_per_user", "20");

        nanos.addAndGet(Duration.ofSeconds(14).toNanos());
        assertThat(service.defaults().maxClipsPerUser()).as("still cached at 14 s").isEqualTo(10);

        nanos.addAndGet(Duration.ofSeconds(2).toNanos());
        assertThat(service.defaults().maxClipsPerUser()).as("reloaded after 15 s").isEqualTo(20);
    }

    @Test
    void zeroCacheTimeReadsEveryTime() {
        LimitsService service = new LimitsService(jdbc, Duration.ZERO, Ticker.systemTicker());

        assertThat(service.defaults().maxBytesPerUser()).isEqualTo(104_857_600L);
        ClipTestSupport.setting(jdbc, "max_bytes_per_user", "5000");

        assertThat(service.defaults().maxBytesPerUser()).isEqualTo(5000L);
    }

    @Test
    void aBrokenSettingStopsTheFeatureInsteadOfMeaningNoLimit() {
        ClipTestSupport.setting(jdbc, "max_clips_per_user", "lots");
        LimitsService service = new LimitsService(jdbc, Duration.ZERO, Ticker.systemTicker());

        assertThatThrownBy(service::defaults).isInstanceOf(IllegalStateException.class);
    }
}
