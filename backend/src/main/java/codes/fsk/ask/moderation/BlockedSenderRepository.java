package codes.fsk.ask.moderation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BlockedSenderRepository extends JpaRepository<BlockedSender, UUID> {

    boolean existsByProfileIdAndAnonymousSessionId(UUID profileId, UUID anonymousSessionId);

    Optional<BlockedSender> findByProfileIdAndAnonymousSessionId(UUID profileId, UUID anonymousSessionId);

    List<BlockedSender> findByProfileIdOrderByCreatedAtDesc(UUID profileId);

    Optional<BlockedSender> findByIdAndProfileId(UUID id, UUID profileId);

    long countByProfileId(UUID profileId);
}
