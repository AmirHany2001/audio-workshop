package com.split.platform;

import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Runs a scheduled task and writes its outcome to job_runs (one row per task, overwritten each time). A task that
 * throws is recorded as FAILED and the exception stops here, so one broken task never stops the others and a scheduler
 * thread never dies. The detail holds counts or an exception class name, never data of users.
 */
@Component
public class JobRunRecorder {

    private static final Logger log = LoggerFactory.getLogger(JobRunRecorder.class);

    private final JdbcClient jdbc;

    JobRunRecorder(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @param task returns a short description of what it did, for example "removed=3" */
    public void run(String name, Supplier<String> task) {
        String status = "OK";
        String detail;
        try {
            detail = task.get();
        } catch (RuntimeException e) {
            status = "FAILED";
            detail = e.getClass().getSimpleName();
            log.warn("scheduled_task_failed task={} error={}", name, detail, e);
        }
        try {
            record(name, status, detail);
        } catch (RuntimeException e) {
            log.warn("scheduled_task_not_recorded task={}", name, e);   // the database itself is the problem
        }
    }

    void record(String name, String status, String detail) {
        String shortDetail = detail == null ? null : (detail.length() > 500 ? detail.substring(0, 500) : detail);
        jdbc.sql("""
                INSERT INTO job_runs (job_name, last_run_at, last_status, detail) VALUES (:n, now(), :s, :d)
                ON CONFLICT (job_name) DO UPDATE SET last_run_at = now(), last_status = :s, detail = :d
                """).param("n", name).param("s", status).param("d", shortDetail).update();
    }
}
