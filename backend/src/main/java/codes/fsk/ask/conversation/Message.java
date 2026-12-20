package codes.fsk.ask.conversation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "messages")
public class Message {

    public static final String ANONYMOUS = "ANONYMOUS";
    public static final String OWNER = "OWNER";

    public static final String PENDING = "PENDING";
    public static final String APPROVED = "APPROVED";
    public static final String REJECTED = "REJECTED";

    @Id
    private UUID id;

    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Column(name = "sender_type", nullable = false, length = 20)
    private String senderType;

    @Column(nullable = false, length = 2000)
    private String content;

    @Column(name = "moderation_status", nullable = false, length = 20)
    private String moderationStatus;

    @Column(nullable = false)
    private boolean flagged;

    @Column(nullable = false)
    private int position;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "approved_at")
    private Instant approvedAt;

    protected Message() {}

    public Message(UUID conversationId, String senderType, String content, String moderationStatus,
                   boolean flagged, int position) {
        Instant now = Instant.now();
        this.id = UUID.randomUUID();
        this.conversationId = conversationId;
        this.senderType = senderType;
        this.content = content;
        this.moderationStatus = moderationStatus;
        this.flagged = flagged;
        this.position = position;
        this.createdAt = now;
        this.updatedAt = now;
        if (APPROVED.equals(moderationStatus)) {
            this.approvedAt = now;
        }
    }

    public UUID getId() { return id; }
    public UUID getConversationId() { return conversationId; }
    public String getSenderType() { return senderType; }
    public String getContent() { return content; }
    public String getModerationStatus() { return moderationStatus; }
    public boolean isFlagged() { return flagged; }
    public int getPosition() { return position; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getApprovedAt() { return approvedAt; }

    public boolean isApproved() { return APPROVED.equals(moderationStatus); }
    public boolean isPending() { return PENDING.equals(moderationStatus); }
    public boolean isAnonymous() { return ANONYMOUS.equals(senderType); }

    public void approve() {
        this.moderationStatus = APPROVED;
        this.approvedAt = Instant.now();
        this.updatedAt = this.approvedAt;
    }

    public void reject() {
        this.moderationStatus = REJECTED;
        this.updatedAt = Instant.now();
    }
}
