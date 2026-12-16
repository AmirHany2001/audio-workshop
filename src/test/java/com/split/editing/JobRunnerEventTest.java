package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.support.PostgresTestConfig;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/** With auto-run on, nobody calls drain(): the JobQueued event after the commit starts the work by itself. */
@SpringBootTest
@Import({PostgresTestConfig.class, ControllableEngine.class})
@TestPropertySource(properties = {"app.jobs.auto-run=true", "app.jobs.poll-interval=PT1H"})
class JobRunnerEventTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JobQueue queue;
    @Autowired
    ControllableEngine.Engine engine;
    @Autowired
    org.springframework.beans.factory.ObjectProvider<com.split.storage.StorageService> storage;

    @BeforeEach
    void setUp() {
        JobTestSupport.clean(jdbc);
        engine.reset();
    }

    @Test
    void enqueueStartsTheJobWithoutAnyoneAsking() throws Exception {
        long owner = JobTestSupport.user(jdbc, "event@example.com");
        UUID clip = JobTestSupport.clip(jdbc, owner, "UPLOADED");
        java.nio.file.Path file = java.nio.file.Files.createTempFile("src", ".bin");
        java.nio.file.Files.writeString(file, "source");
        String key = "src/" + UUID.randomUUID();
        storage.getObject().put(key, file, "audio/mpeg");
        jdbc.sql("UPDATE clips SET source_key = :k WHERE id = :c").param("k", key).param("c", clip).update();

        queue.enqueue(owner, clip);

        JobRunnerTest.awaitTrue("job DONE by itself", () -> "DONE".equals(
                jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", clip).query(String.class).single()));
        assertThat(jdbc.sql("SELECT state FROM edit_jobs WHERE clip_id = :c").param("c", clip).query(String.class)
                .single()).isEqualTo("DONE");
    }
}
