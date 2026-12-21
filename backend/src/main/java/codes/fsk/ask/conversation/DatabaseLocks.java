package codes.fsk.ask.conversation;

import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class DatabaseLocks {

    private final EntityManager entityManager;

    public void lockIdempotencyKey(UUID key) {
        lock("idempotency:" + key);
    }

    public void lockSender(UUID profileId, UUID anonymousSessionId) {
        lock("sender:" + profileId + ":" + anonymousSessionId);
    }

    public void lockUsername(String normalizedUsername) {
        lock("username:" + normalizedUsername);
    }

    private void lock(String key) {
        entityManager.createNativeQuery("select pg_advisory_xact_lock(hashtextextended(cast(:key as text), 0))")
                .setParameter("key", key)
                .getSingleResult();
    }
}
