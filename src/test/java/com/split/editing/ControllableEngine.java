package com.split.editing;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.MDC;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** A fake engine a test can hold, release and make fail. It replaces the real one in the application context. */
@TestConfiguration
class ControllableEngine {

    static final class Engine implements EditEngine {
        volatile CountDownLatch entered = new CountDownLatch(1);
        volatile CountDownLatch release = new CountDownLatch(0);   // 0 = does not wait
        volatile Throwable failWith;
        final java.util.concurrent.atomic.AtomicInteger failuresLeft = new java.util.concurrent.atomic.AtomicInteger(Integer.MAX_VALUE);
        final java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        final AtomicReference<String> jobIdSeenInMdc = new AtomicReference<>();
        final AtomicReference<EditPlan> lastPlan = new AtomicReference<>();

        void reset() {
            entered = new CountDownLatch(1);
            release = new CountDownLatch(0);
            failWith = null;
            failuresLeft.set(Integer.MAX_VALUE);
            calls.set(0);
            jobIdSeenInMdc.set(null);
            lastPlan.set(null);
        }

        void holdNext() {
            release = new CountDownLatch(1);
        }

        @Override
        public EngineResult render(Path source, Path workDir, EditPlan plan) throws EngineException {
            lastPlan.set(plan);
            calls.incrementAndGet();
            jobIdSeenInMdc.set(MDC.get("jobId"));
            entered.countDown();
            try {
                if (!release.await(30, TimeUnit.SECONDS)) {
                    throw new EngineException("TEST_TIMEOUT", "the test never released the engine");
                }
                Throwable t = failuresLeft.getAndDecrement() > 0 ? failWith : null;
                if (t instanceof EngineException e) {
                    throw e;
                }
                if (t instanceof RuntimeException e) {
                    throw e;
                }
                Path out = workDir.resolve("result.mp3");
                Files.writeString(out, "fake audio result");
                return new EngineResult(out, Files.size(out), 1234, "audio/mpeg");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new EngineException("INTERRUPTED", "interrupted");
            } catch (IOException e) {
                throw new EngineException("IO", e.getMessage());
            }
        }
    }

    @Bean
    @Primary
    Engine controllableEngine() {
        return new Engine();
    }
}
