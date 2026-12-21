package codes.fsk.ask.conversation;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<Message, UUID> {

    List<Message> findByConversationIdOrderByPositionAsc(UUID conversationId);

    @Query("select m.conversationId from Message m where m.id = :id")
    Optional<UUID> findConversationIdById(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Message m where m.id = :id")
    Optional<Message> findByIdForUpdate(@Param("id") UUID id);

    List<Message> findByConversationIdInOrderByPositionAsc(Collection<UUID> conversationIds);

    long countByConversationId(UUID conversationId);

    long countByCreatedAtGreaterThanEqual(Instant since);

    @Query("""
            select count(m) from Message m
            where m.conversationId in (select c.id from Conversation c where c.anonymousSessionId = :sessionId)
              and m.senderType = 'ANONYMOUS'
              and m.content = :content
              and m.createdAt >= :since
              and m.conversationId in (select c2.id from Conversation c2 where c2.profileId = :profileId)
            """)
    long countRecentDuplicates(
            @Param("sessionId") UUID sessionId,
            @Param("profileId") UUID profileId,
            @Param("content") String content,
            @Param("since") Instant since);

    @Query("select count(m) from Message m where m.conversationId = :conversationId and m.moderationStatus = 'PENDING'")
    long countPending(@Param("conversationId") UUID conversationId);

    @Query("""
            select m.conversationId, count(m) from Message m
            where m.conversationId in :ids and m.moderationStatus = 'PENDING'
            group by m.conversationId
            """)
    List<Object[]> countPendingByConversationIds(@Param("ids") Collection<UUID> ids);
}
