package com.split.clip;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClipRepository extends JpaRepository<Clip, UUID> {

    /** One aggregate query, served by ix_clips_owner_created. Free states (failed, expired, deleted) are left out. */
    @Query("""
            select new com.split.clip.QuotaUsage(count(c), coalesce(sum(c.quotaBytes), 0L))
            from Clip c where c.owner.id = :ownerId and c.state not in :freeStates
            """)
    QuotaUsage usageOf(@Param("ownerId") Long ownerId, @Param("freeStates") List<ClipState> freeStates);

    /** The newest clips of one user, never more than the page the caller asks for. Deleted clips are hidden. */
    @Query("""
            select c from Clip c where c.owner.id = :ownerId and c.state <> com.split.clip.ClipState.DELETED
            order by c.createdAt desc, c.id desc
            """)
    List<Clip> newest(@Param("ownerId") Long ownerId, org.springframework.data.domain.Pageable page);

    /** One clip of this owner. Someone else's clip gives an empty result, the same as a clip that does not exist. */
    @Query("""
            select c from Clip c where c.id = :id and c.owner.id = :ownerId
            and c.state <> com.split.clip.ClipState.DELETED
            """)
    java.util.Optional<Clip> findOwned(@Param("id") UUID id, @Param("ownerId") Long ownerId);

    /**
     * True while this clip is a source of a merge that is queued or running. Such a clip may not be deleted or edited
     * again: the merge job is about to read its file.
     */
    @Query(value = """
            select exists (select 1 from clip_sources cs join clips d on d.id = cs.derived_clip_id
                           where cs.source_clip_id = :id and d.state in ('QUEUED','PROCESSING'))
            """, nativeQuery = true)
    boolean isInputOfActiveMerge(@Param("id") UUID id);

    /** Every source object key of the user, whatever the clip state (account deletion). */
    @Query("select c.sourceKey from Clip c where c.owner.id = :ownerId and c.sourceKey is not null")
    List<String> sourceKeysOf(@Param("ownerId") Long ownerId);

    /** Every result object key of the user, whatever the clip state (account deletion). */
    @Query("select c.outputKey from Clip c where c.owner.id = :ownerId and c.outputKey is not null")
    List<String> outputKeysOf(@Param("ownerId") Long ownerId);
}
