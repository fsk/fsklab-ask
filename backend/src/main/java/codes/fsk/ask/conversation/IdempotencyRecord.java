package codes.fsk.ask.conversation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "idempotency_records")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IdempotencyRecord {

    public static final String ANONYMOUS_SUBMISSION = "ANONYMOUS_SUBMISSION";
    public static final String ANONYMOUS_REPLY = "ANONYMOUS_REPLY";
    public static final String OWNER_REPLY = "OWNER_REPLY";

    @Id
    @Column(name = "idempotency_key")
    private UUID idempotencyKey;

    @Column(nullable = false, length = 30)
    private String operation;

    @Column(name = "scope_id", nullable = false)
    private UUID scopeId;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "actor_type", nullable = false, length = 20)
    private String actorType;

    @Column(name = "actor_id", nullable = false)
    private UUID actorId;

    @Column(name = "anonymous_session_id")
    private UUID anonymousSessionId;

    @Column(name = "session_token_cipher", length = 256)
    private String sessionTokenCipher;

    @Column(name = "conversation_id")
    private UUID conversationId;

    @Column(name = "message_id")
    private UUID messageId;

    @Column(name = "response_status", length = 20)
    private String responseStatus;

    @Column(name = "response_message", length = 300)
    private String responseMessage;

    @Column(name = "response_pending")
    private Boolean responsePending;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public IdempotencyRecord(UUID idempotencyKey, String operation, UUID scopeId, String requestHash,
                             String actorType, UUID actorId, UUID anonymousSessionId, String sessionTokenCipher,
                             UUID conversationId, UUID messageId, String responseStatus, String responseMessage,
                             Boolean responsePending) {
        this.idempotencyKey = idempotencyKey;
        this.operation = operation;
        this.scopeId = scopeId;
        this.requestHash = requestHash;
        this.actorType = actorType;
        this.actorId = actorId;
        this.anonymousSessionId = anonymousSessionId;
        this.sessionTokenCipher = sessionTokenCipher;
        this.conversationId = conversationId;
        this.messageId = messageId;
        this.responseStatus = responseStatus;
        this.responseMessage = responseMessage;
        this.responsePending = responsePending;
        this.createdAt = Instant.now();
    }
}
