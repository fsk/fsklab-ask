package codes.fsk.ask.conversation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationRepository extends JpaRepository<Conversation, UUID>, ConversationLockRepository {

    long countByProfileIdAndStatus(UUID profileId, String status);

    long countByProfileIdAndStatusNot(UUID profileId, String status);

    long countByProfileIdAndStatusAndOwnerReplied(UUID profileId, String status, boolean ownerReplied);

    long countByProfileIdAndOwnerRepliedAndStatusNot(UUID profileId, boolean ownerReplied, String status);

    long countByCreatedAtGreaterThanEqual(Instant since);

    long countByStatusNot(String status);

    long countByOwnerRepliedAndStatusNot(boolean ownerReplied, String status);

    @Query("select count(c) from Conversation c where c.status = 'PUBLISHED'")
    long countPublished();

    List<Conversation> findByProfileId(UUID profileId);

    @Query(value = """
            select c.* from conversations c
            where c.profile_id = :profileId
              and c.status = 'PUBLISHED'
              and (:filter = 'ALL'
                   or (:filter = 'ANSWERED' and c.owner_replied = true)
                   or (:filter = 'UNANSWERED' and c.owner_replied = false))
              and (cast(:hasCursor as boolean) = false
                   or (case when c.pinned then 1 else 0 end) < (case when cast(:cursorPinned as boolean) then 1 else 0 end)
                   or (c.pinned = cast(:cursorPinned as boolean) and c.last_activity_at < cast(:cursorTime as timestamptz))
                   or (c.pinned = cast(:cursorPinned as boolean) and c.last_activity_at = cast(:cursorTime as timestamptz) and c.id < cast(:cursorId as uuid)))
            order by c.pinned desc, c.last_activity_at desc, c.id desc
            """, nativeQuery = true)
    List<Conversation> findPublicFeed(
            @Param("profileId") UUID profileId,
            @Param("filter") String filter,
            @Param("hasCursor") boolean hasCursor,
            @Param("cursorPinned") boolean cursorPinned,
            @Param("cursorTime") Instant cursorTime,
            @Param("cursorId") UUID cursorId,
            Pageable pageable);

    @Query(value = """
            select c.* from conversations c
            where c.profile_id = :profileId
              and c.status <> 'DELETED'
              and (
                :status = 'ALL'
                or (:status = 'HIDDEN' and c.status = 'HIDDEN')
                or (:status = 'PUBLISHED' and c.status = 'PUBLISHED')
                or (:status = 'ANSWERED' and c.owner_replied = true and c.status <> 'HIDDEN')
                or (:status = 'PENDING' and c.status <> 'HIDDEN' and (
                      c.status = 'PENDING'
                      or exists (select 1 from messages m where m.conversation_id = c.id and m.moderation_status = 'PENDING')
                ))
              )
              and (cast(:hasCursor as boolean) = false
                   or (case when c.pinned then 1 else 0 end) < (case when cast(:cursorPinned as boolean) then 1 else 0 end)
                   or (c.pinned = cast(:cursorPinned as boolean) and c.last_activity_at < cast(:cursorTime as timestamptz))
                   or (c.pinned = cast(:cursorPinned as boolean) and c.last_activity_at = cast(:cursorTime as timestamptz) and c.id < cast(:cursorId as uuid)))
            order by c.pinned desc, c.last_activity_at desc, c.id desc
            """, nativeQuery = true)
    List<Conversation> findOwnerFeed(
            @Param("profileId") UUID profileId,
            @Param("status") String status,
            @Param("hasCursor") boolean hasCursor,
            @Param("cursorPinned") boolean cursorPinned,
            @Param("cursorTime") Instant cursorTime,
            @Param("cursorId") UUID cursorId,
            Pageable pageable);

    @Query(value = """
            select c.* from conversations c
            where c.anonymous_session_id = :sessionId
              and c.status <> 'DELETED'
              and (cast(:hasCursor as boolean) = false
                   or c.last_activity_at < cast(:cursorTime as timestamptz)
                   or (c.last_activity_at = cast(:cursorTime as timestamptz) and c.id < cast(:cursorId as uuid)))
            order by c.last_activity_at desc, c.id desc
            """, nativeQuery = true)
    List<Conversation> findAnonymousInbox(
            @Param("sessionId") UUID sessionId,
            @Param("hasCursor") boolean hasCursor,
            @Param("cursorTime") Instant cursorTime,
            @Param("cursorId") UUID cursorId,
            Pageable pageable);

    @Query("""
            select count(c) from Conversation c
            where c.profileId = :profileId and c.status <> 'DELETED' and c.status <> 'HIDDEN'
              and (c.status = 'PENDING' or exists (
                   select 1 from Message m where m.conversationId = c.id and m.moderationStatus = 'PENDING'))
            """)
    long countPendingForProfile(@Param("profileId") UUID profileId);

    @Modifying
    @Query("delete from Conversation c where c.status = 'DELETED' and c.deletedAt < :before")
    int purgeDeletedBefore(@Param("before") Instant before);
}
