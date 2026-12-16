package com.split.platform;

import jakarta.annotation.PreDestroy;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Runs an external program (ffprobe, ffmpeg) safely. Four traps, four answers:
 * <ul>
 * <li><b>Deadlock.</b> A child writes to pipes of limited size. If nobody reads them the pipe fills and the child
 * blocks forever while we wait for it. Both stdout and stderr are drained by their own threads, always.</li>
 * <li><b>Hang.</b> A program that never ends is killed after the timeout, together with every process it started
 * (the whole tree), otherwise orphans keep using CPU and memory.</li>
 * <li><b>Injection.</b> The command is a list: each element is ONE argument and no shell reads it, so a file name
 * like {@code "a; rm -rf /"} is just a strange file name.</li>
 * <li><b>Leaking secrets.</b> The child gets an almost empty environment (only what a program needs to run), not our
 * JWT secret or database password.</li>
 * </ul>
 * Children that are still running when the application stops are killed (a child does not die with the JVM).
 */
@Component
public class ProcessExecutor {

    private static final Logger log = LoggerFactory.getLogger(ProcessExecutor.class);

    private static final int STDERR_TAIL_BYTES = 8 * 1024;
    private static final Duration DRAIN_WAIT = Duration.ofSeconds(5);
    private static final Duration KILL_WAIT = Duration.ofSeconds(5);

    /** The only variables a child gets: enough to find programs and a temp folder, nothing secret. */
    private static final List<String> SAFE_ENVIRONMENT = List.of("PATH", "SystemRoot", "TEMP", "TMP", "TMPDIR", "LANG",
            "LC_ALL");

    private final Set<Process> running = ConcurrentHashMap.newKeySet();

    /**
     * @param command argument list; the first element is the program
     * @param workDir working directory, or null for the current one
     * @param timeout longest time the program may run
     * @param stdoutLimitBytes 0 throws stdout away, otherwise at most this many bytes are kept
     * @throws ProcessExecutionException when the program cannot be started
     */
    public ProcessResult run(List<String> command, Path workDir, Duration timeout, int stdoutLimitBytes) {
        if (command == null || command.isEmpty() || command.stream().anyMatch(java.util.Objects::isNull)) {
            throw new IllegalArgumentException("command must be a non-empty list without nulls");
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        if (stdoutLimitBytes < 0) {
            throw new IllegalArgumentException("stdoutLimitBytes must not be negative");
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        if (workDir != null) {
            builder.directory(workDir.toFile());
        }
        restrictEnvironment(builder.environment());

        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            // Only the program name, never the arguments (they hold file paths).
            throw new ProcessExecutionException("Cannot start " + programName(command), e);
        }
        running.add(process);
        try {
            closeQuietly(process.getOutputStream());   // nobody types into the child

            RingBuffer stderr = new RingBuffer(STDERR_TAIL_BYTES);
            CappedSink stdout = new CappedSink(stdoutLimitBytes);
            Thread stderrThread = drain(process.getErrorStream(), (b, n) -> stderr.write(b, 0, n), "proc-stderr");
            Thread stdoutThread = drain(process.getInputStream(), stdout::write, "proc-stdout");

            boolean finished = waitFor(process, timeout);
            if (!finished) {
                log.warn("Process {} timed out after {} s and is killed", programName(command), timeout.toSeconds());
                killTree(process);
            }
            join(stderrThread);
            join(stdoutThread);

            int exitCode = finished ? process.exitValue() : -1;
            return new ProcessResult(exitCode, !finished, new String(stderr.toByteArray(), StandardCharsets.UTF_8),
                    stdout.toByteArray(), stdout.truncated());
        } finally {
            running.remove(process);
            if (process.isAlive()) {
                killTree(process);   // we leave early (an exception): never leave a child behind
            }
        }
    }

    /** Called when the application stops: no child outlives us. */
    @PreDestroy
    void killAll() {
        for (Process process : running) {
            killTree(process);
        }
    }

    private static boolean waitFor(Process process, Duration timeout) {
        try {
            return process.waitFor(timeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;   // treated like a timeout: the child is killed, the caller sees the interrupt flag
        }
    }

    /** Children first (the parent's death would make them orphans we can no longer find), then the process itself. */
    private static void killTree(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        try {
            process.waitFor(KILL_WAIT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void restrictEnvironment(Map<String, String> environment) {
        Map<String, String> safe = new java.util.HashMap<>();
        for (String name : SAFE_ENVIRONMENT) {
            String value = System.getenv(name);
            if (value != null) {
                safe.put(name, value);
            }
        }
        environment.clear();
        environment.putAll(safe);
    }

    private interface Sink {
        void accept(byte[] bytes, int length);
    }

    private static Thread drain(InputStream in, Sink sink, String name) {
        Thread thread = new Thread(() -> {
            byte[] buffer = new byte[8192];
            try (in) {
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    sink.accept(buffer, n);
                }
            } catch (IOException e) {
                // The pipe closed because the process was killed: nothing more to read.
            }
        }, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static void join(Thread thread) {
        try {
            thread.join(DRAIN_WAIT.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException e) {
            // already closed
        }
    }

    private static String programName(List<String> command) {
        return Path.of(command.get(0)).getFileName().toString();
    }

    /** Keeps the first {@code limit} bytes of stdout and counts the rest as "truncated". Limit 0 keeps nothing. */
    private static final class CappedSink {

        private final int limit;
        private final ByteArrayOutputStream kept = new ByteArrayOutputStream();
        private boolean truncated;

        CappedSink(int limit) {
            this.limit = limit;
        }

        synchronized void write(byte[] bytes, int length) {
            int room = limit - kept.size();
            if (room > 0) {
                kept.write(bytes, 0, Math.min(room, length));
            }
            if (length > Math.max(room, 0)) {
                truncated = true;
            }
        }

        synchronized byte[] toByteArray() {
            return kept.toByteArray();
        }

        synchronized boolean truncated() {
            return truncated;
        }
    }
}
