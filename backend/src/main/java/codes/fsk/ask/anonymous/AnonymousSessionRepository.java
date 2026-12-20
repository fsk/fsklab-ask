package codes.fsk.ask.anonymous;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AnonymousSessionRepository extends JpaRepository<AnonymousSession, UUID> {

    Optional<AnonymousSession> findByTokenHash(String tokenHash);

    long countByCreatedAtGreaterThanEqual(Instant since);

    @Query("select count(s) from AnonymousSession s where s.lastSeenAt >= :since")
    long countActiveSince(@Param("since") Instant since);

    @Modifying
    @Query("""
            delete from AnonymousSession s
            where s.expiresAt < :before
              and not exists (select 1 from Conversation c where c.anonymousSessionId = s.id)
              and not exists (select 1 from BlockedSender b where b.anonymousSessionId = s.id)
            """)
    int deleteExpiredUnreferenced(@Param("before") Instant before);
}
