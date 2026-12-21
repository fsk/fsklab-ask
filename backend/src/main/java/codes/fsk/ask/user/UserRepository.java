package codes.fsk.ask.user;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<UserAccount, UUID> {

    Optional<UserAccount> findByGoogleSubject(String googleSubject);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserAccount u where u.id = :id")
    Optional<UserAccount> findLockedById(@Param("id") UUID id);

    @Query("""
            select u.sessionVersion as sessionVersion, u.deletedAt as deletedAt, u.emailVerifiedAt as emailVerifiedAt
            from UserAccount u where u.id = :id
            """)
    Optional<SessionState> findSessionState(@Param("id") UUID id);

    interface SessionState {
        int getSessionVersion();
        Instant getDeletedAt();
        Instant getEmailVerifiedAt();
    }

    @Query("select u from UserAccount u where lower(u.email) = lower(:email) and u.deletedAt is null")
    Optional<UserAccount> findActiveByEmail(@Param("email") String email);

    @Query("select count(u) from UserAccount u where u.deletedAt is null")
    long countActive();

    @Query("select count(u) from UserAccount u where u.deletedAt is null and u.createdAt >= :since")
    long countCreatedSince(@Param("since") Instant since);
}
