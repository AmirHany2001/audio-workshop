package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.support.PostgresTestConfig;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import({PostgresTestConfig.class, ControllableEngine.class})
class QueueStatusTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JobQueue queue;

    @BeforeEach
    void setUp() {
        JobTestSupport.clean(jdbc);
    }

    @Test
    void anEmptyQueueHasNoStatusLine() {
        assertThat(queue.status()).isEmpty();
    }

    @Test
    void itCountsWaitingJobsAndTheAgeOfTheOldest() {
        long owner = JobTestSupport.user(jdbc, "q@example.com");
        var a = JobTestSupport.clip(jdbc, owner, "QUEUED");
        var b = JobTestSupport.clip(jdbc, owner, "QUEUED");
        var c = JobTestSupport.clip(jdbc, owner, "PROCESSING");
        JobTestSupport.job(jdbc, owner, a, "QUEUED", Instant.now().minusSeconds(120));
        JobTestSupport.job(jdbc, owner, b, "QUEUED", Instant.now().minusSeconds(10));
        JobTestSupport.job(jdbc, owner, c, "PROCESSING", Instant.now().minusSeconds(500));

        var status = queue.status().orElseThrow();

        assertThat(status.queued()).isEqualTo(2);
        assertThat(status.oldestWaitingSeconds()).isBetween(118L, 125L);
    }
}
