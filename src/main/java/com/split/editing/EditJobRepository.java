package com.split.editing;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EditJobRepository extends JpaRepository<EditJob, Long> {

    /**
     * The next job this application may run, LOCKED for this transaction. SKIP LOCKED is the whole trick: a row
     * another worker has locked is skipped (not waited for), so every worker gets a different job and nobody blocks.
     * The ordering is "oldest due first". The time comes from our Clock so tests control it.
     */
    @Query(value = """
            SELECT * FROM edit_jobs
            WHERE state = 'QUEUED' AND runner = 'APP' AND type = 'EDIT' AND run_after <= :now
            ORDER BY run_after, id
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<EditJob> lockNextDue(@Param("now") Instant now);

    /**
     * The fenced finish: changes the job only if it is still PROCESSING, locked by this worker, on this attempt.
     * Returns the number of rows changed: 0 means someone else owns the job now.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE edit_jobs SET state = :state, finished_at = :now, error = :error
            WHERE id = :id AND state = 'PROCESSING' AND locked_by = :lockedBy AND attempts = :attempt
            """, nativeQuery = true)
    int finishOwned(@Param("id") Long id, @Param("lockedBy") String lockedBy, @Param("attempt") int attempt,
            @Param("state") String state, @Param("now") Instant now, @Param("error") String error);

    /** The fenced retry: back to QUEUED, due at {@code runAfter}, unlocked. 0 rows means someone else owns the job. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE edit_jobs SET state = 'QUEUED', run_after = :runAfter, locked_at = NULL, locked_by = NULL,
                                 started_at = NULL, error = :error
            WHERE id = :id AND state = 'PROCESSING' AND locked_by = :lockedBy AND attempts = :attempt
            """, nativeQuery = true)
    int requeueOwned(@Param("id") Long id, @Param("lockedBy") String lockedBy, @Param("attempt") int attempt,
            @Param("runAfter") Instant runAfter, @Param("error") String error);
}
