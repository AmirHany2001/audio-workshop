package com.split.clip;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ClipRepository extends JpaRepository<Clip, UUID> {

    /** One aggregate query, served by ix_clips_owner_created. Free states (failed, expired, deleted) are left out. */
    @Query("""
            select new com.split.clip.QuotaUsage(count(c), coalesce(sum(c.quotaBytes), 0L))
            from Clip c where c.owner.id = :ownerId and c.state not in :freeStates
            """)
    QuotaUsage usageOf(@Param("ownerId") Long ownerId, @Param("freeStates") List<ClipState> freeStates);
}
