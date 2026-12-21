package codes.fsk.ask.conversation;

import java.util.Optional;
import java.util.UUID;

public interface ConversationLockRepository {

    /**
     * Locks the conversation row with {@code SELECT ... FOR UPDATE} and reloads its
     * committed state, even when the entity is already present in the persistence context.
     */
    Optional<Conversation> findByIdForUpdate(UUID id);
}
