package com.split.editing;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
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
}
