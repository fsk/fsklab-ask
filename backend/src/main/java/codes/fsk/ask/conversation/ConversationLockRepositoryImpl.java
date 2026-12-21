package codes.fsk.ask.conversation;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PersistenceContext;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.ObjectDeletedException;

public class ConversationLockRepositoryImpl implements ConversationLockRepository {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public Optional<Conversation> findByIdForUpdate(UUID id) {
        Conversation conversation;
        try {
            conversation = entityManager.find(Conversation.class, id, LockModeType.PESSIMISTIC_WRITE);
        } catch (EntityNotFoundException | ObjectDeletedException | OptimisticLockException ex) {
            // The row was deleted by a concurrent transaction, for example account deletion.
            return Optional.empty();
        }
        if (conversation == null) {
            return Optional.empty();
        }
        try {
            // A locking read returns an already managed instance without replacing its fields.
            // Refresh after the lock so business checks observe the latest committed row.
            entityManager.refresh(conversation, LockModeType.PESSIMISTIC_WRITE);
        } catch (EntityNotFoundException | ObjectDeletedException ex) {
            return Optional.empty();
        } catch (OptimisticLockException ex) {
            // The row was deleted by a concurrent transaction, for example account deletion.
            return Optional.empty();
        }
        return Optional.of(conversation);
    }
}
