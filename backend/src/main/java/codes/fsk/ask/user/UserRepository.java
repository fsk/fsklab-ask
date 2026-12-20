package codes.fsk.ask.user;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<UserAccount, UUID> {

    Optional<UserAccount> findByGoogleSubject(String googleSubject);

    @Query("select u from UserAccount u where lower(u.email) = lower(:email) and u.deletedAt is null")
    Optional<UserAccount> findActiveByEmail(@Param("email") String email);

    @Query("select count(u) from UserAccount u where u.deletedAt is null")
    long countActive();

    @Query("select count(u) from UserAccount u where u.deletedAt is null and u.createdAt >= :since")
    long countCreatedSince(@Param("since") Instant since);
}
