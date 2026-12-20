package codes.fsk.ask.moderation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "blocked_senders")
public class BlockedSender {

    @Id
    private UUID id;

    @Column(name = "profile_id", nullable = false)
    private UUID profileId;

    @Column(name = "anonymous_session_id", nullable = false)
    private UUID anonymousSessionId;

    @Column(name = "source_conversation_id")
    private UUID sourceConversationId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected BlockedSender() {}

    public BlockedSender(UUID profileId, UUID anonymousSessionId, UUID sourceConversationId) {
        this.id = UUID.randomUUID();
        this.profileId = profileId;
        this.anonymousSessionId = anonymousSessionId;
        this.sourceConversationId = sourceConversationId;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getProfileId() { return profileId; }
    public UUID getAnonymousSessionId() { return anonymousSessionId; }
    public UUID getSourceConversationId() { return sourceConversationId; }
    public Instant getCreatedAt() { return createdAt; }
}
