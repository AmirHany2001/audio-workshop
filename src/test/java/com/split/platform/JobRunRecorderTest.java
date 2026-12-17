package com.split.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.support.PostgresTestConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(PostgresTestConfig.class)
class JobRunRecorderTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JobRunRecorder recorder;

    @BeforeEach
    void setUp() {
        jdbc.sql("DELETE FROM job_runs").update();
    }

    private String row(String name) {
        return jdbc.sql("SELECT last_status || '/' || coalesce(detail,'') FROM job_runs WHERE job_name = :n")
                .param("n", name).query(String.class).single();
    }

    @Test
    void aSuccessfulTaskIsRecordedWithItsDetail() {
        recorder.run("T1", () -> "removed=3");

        assertThat(row("T1")).isEqualTo("OK/removed=3");
    }

    @Test
    void aTaskThatThrowsIsRecordedAsFailedAndTheExceptionStopsHere() {
        recorder.run("T2", () -> {
            throw new IllegalStateException("boom with private data");
        });

        assertThat(row("T2")).isEqualTo("FAILED/IllegalStateException");
    }

    @Test
    void theSameTaskKeepsOneRowThatIsOverwritten() {
        recorder.run("T3", () -> {
            throw new IllegalStateException();
        });
        recorder.run("T3", () -> "ok");

        assertThat(jdbc.sql("SELECT count(*) FROM job_runs WHERE job_name = 'T3'").query(Integer.class).single()).isEqualTo(1);
        assertThat(row("T3")).isEqualTo("OK/ok");
    }

    @Test
    void aLongDetailIsCut() {
        recorder.run("T4", () -> "x".repeat(900));

        assertThat(jdbc.sql("SELECT length(detail) FROM job_runs WHERE job_name = 'T4'").query(Integer.class).single())
                .isEqualTo(500);
    }

    @Test
    void theWorkFolderIsEmptiedAtStartup(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("job-1/inner"));
        Files.writeString(dir.resolve("job-1/inner/a.bin"), "x");
        Files.writeString(dir.resolve("upload-2.tmp"), "y");

        int removed = new WorkDirCleaner(dir.toString(), true).clean();

        assertThat(removed).isEqualTo(2);
        try (var left = Files.list(dir)) {
            assertThat(left).isEmpty();
        }
        assertThat(Files.isDirectory(dir)).as("the folder itself stays").isTrue();
        assertThat(new WorkDirCleaner(dir.resolve("missing").toString(), true).clean()).isZero();
    }
}
