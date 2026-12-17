package com.split.editing;

import jakarta.annotation.PreDestroy;
import java.util.Optional;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Takes due jobs from the queue and runs them on a small bounded pool. A permit is taken BEFORE a job is claimed, so
 * the application never owns more jobs than it can run: the rest stay QUEUED in the database.
 * Wakes up on the {@link JobQueued} event (after commit), at startup and on a slow safety poll.
 */
@Component
public class JobRunner {

    private static final Logger log = LoggerFactory.getLogger(JobRunner.class);

    private final JobQueue queue;
    private final EditJobHandler handler;
    private final WorkerIdentity worker;
    private final boolean autoRun;
    private final Semaphore permits;
    private final ThreadPoolExecutor jobExecutor;
    private final ThreadPoolExecutor wakeExecutor;
    private final ScheduledThreadPoolExecutor delayedWake;
    private final Clock clock;
    private volatile boolean stopping;

    JobRunner(JobQueue queue, EditJobHandler handler, WorkerIdentity worker,
            Clock clock, @Value("${app.jobs.threads:1}") int threads, @Value("${app.jobs.auto-run:true}") boolean autoRun) {
        this.queue = queue;
        this.handler = handler;
        this.worker = worker;
        this.autoRun = autoRun;
        this.clock = clock;
        this.delayedWake = new ScheduledThreadPoolExecutor(1, named("job-retry-"));
        this.delayedWake.setRemoveOnCancelPolicy(true);
        this.permits = new Semaphore(threads);
        // The permits are the bound: a job is only claimed while a permit is free, so at most `threads` tasks exist and
        // this queue never holds more than the few that a finishing thread has not yet picked up. (A SynchronousQueue
        // would wrongly reject a task in the instant between a permit release and the thread returning to the pool.)
        this.jobExecutor = new ThreadPoolExecutor(threads, threads, 0, TimeUnit.SECONDS,
                new java.util.concurrent.LinkedBlockingQueue<>(), named("job-"));
        // One thread that claims. At most one extra wake-up waits; more are dropped (one drain covers them all).
        this.wakeExecutor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
                new java.util.concurrent.ArrayBlockingQueue<>(1), named("job-poller-"),
                new ThreadPoolExecutor.DiscardPolicy());
    }

    private static java.util.concurrent.ThreadFactory named(String prefix) {
        java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger();
        return r -> {
            Thread t = new Thread(r, prefix + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
    }

    /**
     * Runs on a different thread on purpose: an AFTER_COMMIT listener still shares the finished transaction's
     * resources, so a database call made directly here would not commit.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onJobQueued(JobQueued event) {
        wake();
    }

    /**
     * A failed job waits until its back-off ends. The slow safety poll would notice it late (minutes), so wake up at its
     * due time. The timer lives in memory: after a restart the startup poll finds the job instead.
     */
    @EventListener
    void onJobRescheduled(JobRescheduled event) {
        if (!autoRun || stopping) {
            return;
        }
        long delayMs = Math.max(0, Duration.between(clock.instant(), event.runAfter()).toMillis()) + 50;
        try {
            delayedWake.schedule(this::wake, delayMs, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            // shutting down
        }
    }

    @Scheduled(initialDelayString = "PT15S", fixedDelayString = "${app.jobs.poll-interval:PT5M}")
    void safetyPoll() {
        logQueueStatus();
        wake();
    }

    /** The queue's size and the age of its oldest waiting job, in the log: the poor man's metric (L70). */
    private void logQueueStatus() {
        try {
            queue.status().ifPresent(s -> log.info("queue_status queued={} oldestWaitingSeconds={}", s.queued(), s.oldestWaitingSeconds()));
        } catch (RuntimeException e) {
            log.warn("queue_status_failed error={}", e.getClass().getSimpleName());
        }
    }

    private void wake() {
        if (autoRun && !stopping) {
            try {
                wakeExecutor.execute(this::drain);
            } catch (RejectedExecutionException e) {
                // shutting down
            }
        }
    }

    /** Claims and starts jobs until no permit is free or nothing is due. Safe to call from any thread. */
    public synchronized int drain() {
        int started = 0;
        while (!stopping && permits.tryAcquire()) {
            boolean handedOver = false;
            try {
                Optional<JobQueue.ClaimedJob> claimed = queue.claim(worker.id());
                if (claimed.isEmpty()) {
                    break;
                }
                JobQueue.ClaimedJob job = claimed.get();
                jobExecutor.execute(() -> {
                    try {
                        handler.run(job);
                    } finally {
                        permits.release();
                        wake();   // a permit is free again: maybe more is waiting
                    }
                });
                handedOver = true;
                started++;
            } catch (RuntimeException e) {
                log.error("job_claim_failed", e);
                break;
            } finally {
                if (!handedOver) {
                    permits.release();
                }
            }
        }
        return started;
    }

    /** How many jobs this application is running right now. */
    public int running() {
        return jobExecutor.getActiveCount();
    }

    @PreDestroy
    void stop() {
        stopping = true;
        wakeExecutor.shutdownNow();
        delayedWake.shutdownNow();
        jobExecutor.shutdown();
        try {
            if (!jobExecutor.awaitTermination(20, TimeUnit.SECONDS)) {
                log.warn("job_shutdown_timeout: a job is still running, it stays PROCESSING for recovery");
                jobExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
