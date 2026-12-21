package codes.fsk.ask.moderation;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BlockedSenderRepository extends JpaRepository<BlockedSender, UUID> {

    boolean existsByProfileIdAndAnonymousSessionId(UUID profileId, UUID anonymousSessionId);

    Optional<BlockedSender> findByProfileIdAndAnonymousSessionId(UUID profileId, UUID anonymousSessionId);

    List<BlockedSender> findByProfileIdOrderByCreatedAtDesc(UUID profileId);

    Optional<BlockedSender> findByIdAndProfileId(UUID id, UUID profileId);

    long countByProfileId(UUID profileId);

    @Query("""
            select b.anonymousSessionId from BlockedSender b
            where b.profileId = :profileId and b.anonymousSessionId in :sessionIds
            """)
    List<UUID> findBlockedSessionIds(@Param("profileId") UUID profileId,
                                    @Param("sessionIds") Collection<UUID> sessionIds);

    @Query("""
            select b.profileId from BlockedSender b
            where b.anonymousSessionId = :sessionId and b.profileId in :profileIds
            """)
    List<UUID> findBlockedProfileIds(@Param("sessionId") UUID sessionId,
                                    @Param("profileIds") Collection<UUID> profileIds);

    @Modifying(flushAutomatically = true)
    @Query(value = """
            insert into blocked_senders (id, profile_id, anonymous_session_id, source_conversation_id, created_at)
            values (:id, :profileId, :anonymousSessionId, :sourceConversationId, :createdAt)
            on conflict (profile_id, anonymous_session_id) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id,
                       @Param("profileId") UUID profileId,
                       @Param("anonymousSessionId") UUID anonymousSessionId,
                       @Param("sourceConversationId") UUID sourceConversationId,
                       @Param("createdAt") Instant createdAt);
}
