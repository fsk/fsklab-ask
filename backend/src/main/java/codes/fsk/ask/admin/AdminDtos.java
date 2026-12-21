package codes.fsk.ask.admin;

import java.time.Instant;
import java.util.UUID;

public final class AdminDtos {

    private AdminDtos() {}

    public record ReportView(UUID id, UUID conversationId, UUID messageId, String reason, String details,
                             String reporterType, String status, String resolutionNote, Instant createdAt,
                             String username, String conversationStatus) {}

    public record ResolveRequest(String status, String note, Boolean hideConversation) {}
}
