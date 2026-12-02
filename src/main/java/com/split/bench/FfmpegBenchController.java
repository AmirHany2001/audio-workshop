package com.split.bench;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * TEMPORARY (task S0-5): measures time and memory of a 10-minute FFmpeg encode and trim on the real host.
 * It exists only when app.bench.token is set, and every call needs that token. Delete it after the measurement.
 */
@RestController
@RequestMapping("/api/v1/bench")
@ConditionalOnProperty("app.bench.token")
class FfmpegBenchController {

    private static final Logger log = LoggerFactory.getLogger(FfmpegBenchController.class);
    private static final long STEP_TIMEOUT_SECONDS = 600;

    private final byte[] token;
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicReference<Report> last = new AtomicReference<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    FfmpegBenchController(Environment environment) {
        this.token = environment.getRequiredProperty("app.bench.token").getBytes(StandardCharsets.UTF_8);
    }

    record Step(String name, double seconds, long ffmpegPeakRssMb, int exitCode, long outputBytes) {
    }

    record Report(String status, String startedAt, List<Step> steps, Map<String, String> memory, String error) {
    }

    @PostMapping
    ResponseEntity<?> start(@RequestHeader(value = "X-Bench-Token", required = false) String given) {
        if (!authorized(given)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!running.compareAndSet(false, true)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("status", "already running"));
        }
        last.set(new Report("RUNNING", Instant.now().toString(), List.of(), Map.of(), null));
        executor.submit(this::runAll);
        return ResponseEntity.accepted().body(Map.of("status", "started"));
    }

    @GetMapping
    ResponseEntity<?> result(@RequestHeader(value = "X-Bench-Token", required = false) String given) {
        if (!authorized(given)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        Report report = last.get();
        return ResponseEntity.ok(report != null ? report : Map.of("status", "never run"));
    }

    private boolean authorized(String given) {
        return given != null && MessageDigest.isEqual(token, given.getBytes(StandardCharsets.UTF_8));
    }

    private void runAll() {
        String startedAt = Instant.now().toString();
        List<Step> steps = new ArrayList<>();
        Path dir = null;
        try {
            dir = Files.createTempDirectory("bench");
            Path source = dir.resolve("in.mp3");
            Path trimmed = dir.resolve("out.mp3");

            // 10 minutes of stereo pink noise as MP3 (noise is a harder case than silence or a sine).
            steps.add(run("generate-10min-mp3", source, List.of("ffmpeg", "-nostdin", "-y", "-loglevel", "error",
                    "-f", "lavfi", "-i", "anoisesrc=d=600:c=pink:r=44100", "-ac", "2",
                    "-c:a", "libmp3lame", "-b:a", "128k", source.toString())));

            // The real edit shape: cut 2:00 to 5:00 and re-encode to a standard MP3.
            steps.add(run("trim-2m-to-5m", trimmed, List.of("ffmpeg", "-nostdin", "-y", "-loglevel", "error",
                    "-ss", "120", "-to", "300", "-i", source.toString(),
                    "-c:a", "libmp3lame", "-b:a", "128k", trimmed.toString())));

            last.set(new Report("DONE", startedAt, steps, memorySnapshot(), null));
        } catch (Exception e) {
            log.warn("bench failed", e);
            last.set(new Report("FAILED", startedAt, steps, memorySnapshot(), e.toString()));
        } finally {
            deleteQuietly(dir);
            running.set(false);
        }
    }

    private Step run(String name, Path output, List<String> command) throws IOException, InterruptedException {
        long start = System.nanoTime();
        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
        long peakKb = 0;
        while (!process.waitFor(200, TimeUnit.MILLISECONDS)) {
            peakKb = Math.max(peakKb, readVmHwmKb(process.pid()));
            if (System.nanoTime() - start > TimeUnit.SECONDS.toNanos(STEP_TIMEOUT_SECONDS)) {
                process.destroyForcibly();
                throw new IOException(name + " timed out");
            }
        }
        double seconds = (System.nanoTime() - start) / 1_000_000_000.0;
        long size = Files.exists(output) ? Files.size(output) : 0;
        Step step = new Step(name, Math.round(seconds * 10) / 10.0, peakKb / 1024, process.exitValue(), size);
        log.info("bench step {}", step);
        if (step.exitCode() != 0) {
            throw new IOException(name + " exited with " + step.exitCode());
        }
        return step;
    }

    /** Peak resident memory of a process in KB (Linux only; 0 elsewhere). */
    private static long readVmHwmKb(long pid) {
        try {
            for (String line : Files.readAllLines(Path.of("/proc/" + pid + "/status"))) {
                if (line.startsWith("VmHWM:")) {
                    return Long.parseLong(line.replaceAll("\\D", ""));
                }
            }
        } catch (IOException | NumberFormatException e) {
            // process already gone or not Linux
        }
        return 0;
    }

    /** Container-wide memory (what the kernel OOM killer looks at) plus JVM heap numbers. */
    private static Map<String, String> memorySnapshot() {
        Runtime rt = Runtime.getRuntime();
        return Map.of(
                "jvmMaxHeapMb", String.valueOf(rt.maxMemory() / (1024 * 1024)),
                "jvmUsedHeapMb", String.valueOf((rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)),
                "containerLimitMb", cgroupMb("/sys/fs/cgroup/memory.max", "/sys/fs/cgroup/memory/memory.limit_in_bytes"),
                "containerPeakMb", cgroupMb("/sys/fs/cgroup/memory.peak", "/sys/fs/cgroup/memory/memory.max_usage_in_bytes"),
                "containerNowMb", cgroupMb("/sys/fs/cgroup/memory.current", "/sys/fs/cgroup/memory/memory.usage_in_bytes"));
    }

    private static String cgroupMb(String... files) {
        for (String file : files) {
            try {
                String text = Files.readString(Path.of(file)).trim();
                return text.equals("max") ? "unlimited" : String.valueOf(Long.parseLong(text) / (1024 * 1024));
            } catch (IOException | NumberFormatException e) {
                // try the next file (cgroup v1 vs v2)
            }
        }
        return "n/a";
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null) {
            return;
        }
        try (var files = Files.list(dir)) {
            files.forEach(f -> f.toFile().delete());
            Files.deleteIfExists(dir);
        } catch (IOException e) {
            log.warn("could not clean {}", dir, e);
        }
    }
}
