package codes.fsk.ask.conversation;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdempotencyRepository extends JpaRepository<IdempotencyRecord, UUID> {

    @Modifying
    @Query(value = "delete from idempotency_records where created_at < :before", nativeQuery = true)
    int deleteOlderThan(@Param("before") Instant before);
}
