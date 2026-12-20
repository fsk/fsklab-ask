package codes.fsk.ask.moderation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "reports")
public class Report {

    @Id
    private UUID id;

    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Column(name = "message_id")
    private UUID messageId;

    @Column(nullable = false, length = 40)
    private String reason;

    @Column(length = 500)
    private String details;

    @Column(name = "reporter_type", nullable = false, length = 20)
    private String reporterType;

    @Column(nullable = false, length = 20)
    private String status = "OPEN";

    @Column(name = "resolution_note", length = 500)
    private String resolutionNote;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    protected Report() {}

    public Report(UUID conversationId, UUID messageId, String reason, String details, String reporterType) {
        Instant now = Instant.now();
        this.id = UUID.randomUUID();
        this.conversationId = conversationId;
        this.messageId = messageId;
        this.reason = reason;
        this.details = details;
        this.reporterType = reporterType;
        this.status = "OPEN";
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getConversationId() { return conversationId; }
    public UUID getMessageId() { return messageId; }
    public String getReason() { return reason; }
    public String getDetails() { return details; }
    public String getReporterType() { return reporterType; }
    public String getStatus() { return status; }
    public String getResolutionNote() { return resolutionNote; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getResolvedAt() { return resolvedAt; }

    public void resolve(String status, String note) {
        Instant now = Instant.now();
        this.status = status;
        this.resolutionNote = note;
        this.resolvedAt = now;
        this.updatedAt = now;
    }
}
