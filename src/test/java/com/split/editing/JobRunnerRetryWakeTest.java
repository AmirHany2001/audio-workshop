package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/** With auto-run on and a one second back-off, a failed job comes back and finishes by itself. */
@SpringBootTest
@Import({PostgresTestConfig.class, ControllableEngine.class})
@TestPropertySource(properties = {"app.jobs.auto-run=true", "app.jobs.poll-interval=PT1H",
        "app.jobs.retry-delays=PT1S,PT1S,PT1S"})
class JobRunnerRetryWakeTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JobQueue queue;
    @Autowired
    ControllableEngine.Engine engine;
    @Autowired
    StorageService storage;

    @BeforeEach
    void setUp() {
        JobTestSupport.clean(jdbc);
        engine.reset();
    }

    @Test
    void theRunnerWakesAtTheDueTimeWithoutAnyoneAsking() throws Exception {
        long owner = JobTestSupport.user(jdbc, "wake@example.com");
        UUID clip = JobTestSupport.clip(jdbc, owner, "UPLOADED");
        Path file = Files.createTempFile("src", ".bin");
        Files.writeString(file, "source");
        String key = "src/" + UUID.randomUUID();
        storage.put(key, file, "audio/mpeg");
        jdbc.sql("UPDATE clips SET source_key = :k WHERE id = :c").param("k", key).param("c", clip).update();
        engine.failWith = new IllegalStateException("once");
        engine.failuresLeft.set(1);

        queue.enqueue(owner, clip);

        JobRunnerTest.awaitTrue("DONE after one retry", () -> "DONE".equals(
                jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", clip).query(String.class).single()));
        assertThat(jdbc.sql("SELECT attempts FROM edit_jobs WHERE clip_id = :c").param("c", clip).query(Integer.class)
                .single()).isEqualTo(2);
        assertThat(engine.calls.get()).isEqualTo(2);
    }
}
