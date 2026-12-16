package com.split.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProcessExecutorTest {

    private final ProcessExecutor executor = new ProcessExecutor();

    private static List<String> child(String... args) {
        List<String> command = new ArrayList<>();
        command.add(ChildProgram.javaBin());
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(ChildProgram.class.getName());
        command.addAll(List.of(args));
        return command;
    }

    private ProcessResult run(int stdoutLimit, Duration timeout, String... args) {
        return executor.run(child(args), null, timeout, stdoutLimit);
    }

    @Test
    void successAndExitCodeAreReported() {
        assertThat(run(0, Duration.ofSeconds(30), "exit", "0").succeeded()).isTrue();
        ProcessResult failed = run(0, Duration.ofSeconds(30), "exit", "3");
        assertThat(failed.exitCode()).isEqualTo(3);
        assertThat(failed.succeeded()).isFalse();
        assertThat(failed.timedOut()).isFalse();
    }

    @Test
    void aHangingProgramIsKilledWithinTheTimeout() {
        long start = System.nanoTime();
        ProcessResult result = run(0, Duration.ofSeconds(2), "sleep");
        long seconds = Duration.ofNanos(System.nanoTime() - start).toSeconds();

        assertThat(result.timedOut()).isTrue();
        assertThat(result.exitCode()).isEqualTo(-1);
        assertThat(seconds).isLessThan(15);   // far below the 60 s the child wanted to sleep
    }

    @Test
    void theWholeProcessTreeIsKilledNotOnlyTheParent() throws Exception {
        ProcessResult result = run(100, Duration.ofSeconds(4), "parent");
        long grandchildPid = Long.parseLong(new String(result.stdout(), StandardCharsets.UTF_8).trim());

        assertThat(result.timedOut()).isTrue();
        Optional<ProcessHandle> grandchild = ProcessHandle.of(grandchildPid);
        // allow the OS a moment to finish reaping
        for (int i = 0; i < 50 && grandchild.map(ProcessHandle::isAlive).orElse(false); i++) {
            Thread.sleep(100);
        }
        assertThat(grandchild.map(ProcessHandle::isAlive).orElse(false)).as("no orphan is left behind").isFalse();
    }

    @Test
    void fiveMegabytesOnStderrDoNotDeadlockAndOnlyTheTailIsKept() {
        ProcessResult result = run(0, Duration.ofSeconds(60), "stderr-flood");

        assertThat(result.timedOut()).isFalse();
        assertThat(result.exitCode()).isZero();
        assertThat(result.stderrTail().length()).isLessThanOrEqualTo(8 * 1024);
        assertThat(result.stderrTail()).endsWith("THE-END");
    }

    @Test
    void stdoutIsCutAtTheLimitAndFlaggedButStillDrained() {
        ProcessResult result = run(1024 * 1024, Duration.ofSeconds(60), "stdout-flood");

        assertThat(result.exitCode()).isZero();   // 3 MB did not block the child
        assertThat(result.stdout()).hasSize(1024 * 1024);
        assertThat(result.stdoutTruncated()).isTrue();
    }

    @Test
    void stdoutBelowTheLimitIsReturnedWhole() {
        ProcessResult result = run(1024, Duration.ofSeconds(30), "echo", "hello", "world");

        assertThat(new String(result.stdout(), StandardCharsets.UTF_8)).isEqualTo("hello|world");
        assertThat(result.stdoutTruncated()).isFalse();
    }

    @Test
    void shellCharactersInAnArgumentAreJustText(@TempDir Path dir) {
        String nasty = "a; touch hacked && echo $HOME `id`";
        ProcessResult result = executor.run(child("echo", nasty), dir, Duration.ofSeconds(30), 1024);

        assertThat(new String(result.stdout(), StandardCharsets.UTF_8)).isEqualTo(nasty);
        assertThat(Files.exists(dir.resolve("hacked"))).isFalse();
    }

    @Test
    void secretsInOurEnvironmentAreNotPassedToTheChild() {
        // PATH is allowed, a name that is not on the allowlist never arrives. USERNAME/USER exist on the test machine.
        String secret = System.getenv("USERNAME") != null ? "USERNAME" : "USER";
        assertThat(System.getenv(secret)).isNotNull();

        ProcessResult result = run(100, Duration.ofSeconds(30), "env", secret);

        assertThat(new String(result.stdout(), StandardCharsets.UTF_8)).isEqualTo("absent");
    }

    @Test
    void stdinIsClosedSoAProgramWaitingForInputEnds() {
        ProcessResult result = run(100, Duration.ofSeconds(30), "stdin");

        assertThat(result.timedOut()).isFalse();
        assertThat(new String(result.stdout(), StandardCharsets.UTF_8)).isEqualTo("-1");
    }

    @Test
    void aMissingProgramIsAClearErrorWithoutTheArguments() {
        assertThatThrownBy(() -> executor.run(List.of("no-such-program-xyz", "/secret/path.mp3"), null,
                Duration.ofSeconds(5), 0))
                .isInstanceOf(ProcessExecutionException.class)
                .hasMessage("Cannot start no-such-program-xyz");
    }

    @Test
    void badInputIsRejected() {
        assertThatThrownBy(() -> executor.run(List.of(), null, Duration.ofSeconds(1), 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> executor.run(List.of("x"), null, Duration.ZERO, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> executor.run(List.of("x"), null, Duration.ofSeconds(1), -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void killAllStopsRunningChildrenWhenTheApplicationShutsDown() throws Exception {
        CompletableFuture<ProcessResult> running = CompletableFuture
                .supplyAsync(() -> run(0, Duration.ofSeconds(60), "sleep"));
        Thread.sleep(1500);   // let it start

        executor.killAll();

        ProcessResult result = running.get(20, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(result.succeeded()).isFalse();
        assertThat(result.exitCode()).isNotZero();
    }

    @Test
    void ringBufferKeepsTheLastBytesInOrder() {
        RingBuffer buffer = new RingBuffer(5);
        buffer.write("abc".getBytes(StandardCharsets.UTF_8), 0, 3);
        assertThat(new String(buffer.toByteArray(), StandardCharsets.UTF_8)).isEqualTo("abc");
        buffer.write("defgh".getBytes(StandardCharsets.UTF_8), 0, 5);
        assertThat(new String(buffer.toByteArray(), StandardCharsets.UTF_8)).isEqualTo("defgh");
        buffer.write("ij".getBytes(StandardCharsets.UTF_8), 0, 2);
        assertThat(new String(buffer.toByteArray(), StandardCharsets.UTF_8)).isEqualTo("fghij");
    }
}
