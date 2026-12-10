package com.split.identity;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface MailOutboxRepository extends JpaRepository<MailOutbox, Long> {

    /**
     * Takes up to "limit" due rows and locks them until the transaction ends. SKIP LOCKED: a row that another
     * worker has locked is skipped instead of waited for, so workers running together take different rows.
     */
    @Query(value = """
            SELECT * FROM mail_outbox
             WHERE status = 'PENDING' AND next_attempt_at <= :now
             ORDER BY id
             LIMIT :limit
             FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<MailOutbox> lockDue(@Param("now") Instant now, @Param("limit") int limit);

    /** Used for the cooldown: was a mail of this type queued for this account very recently? */
    boolean existsByUserIdAndTypeAndCreatedAtAfter(Long userId, MailOutboxType type, Instant since);
}
