package codes.fsk.ask.conversation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ConversationDtos {
    private ConversationDtos() {}

    public record ProfileSummary(String username, String displayName, String avatarUrl, String profileUrl) {}

    public record MessageView(
            UUID id,
            String senderType,
            String authorLabel,
            String content,
            Instant createdAt,
            String moderationStatus,
            boolean flagged,
            Long moderationRevision
    ) {}

    public record Viewer(
            String role,
            boolean canReply,
            boolean canEnd,
            boolean canManage
    ) {}

    public record ConversationView(
            UUID id,
            ProfileSummary profile,
            String category,
            String categoryLabel,
            String status,
            boolean pinned,
            boolean closed,
            boolean answered,
            Instant createdAt,
            Instant lastActivityAt,
            List<MessageView> messages,
            Viewer viewer,
            int pendingMessageCount,
            boolean senderBlocked,
            String publicUrl,
            boolean hiddenFromPublic
    ) {}

    public record Page<T>(List<T> items, String nextCursor, boolean hasMore) {}

    public record SubmitRequest(String category, String content, String captchaToken, Boolean acknowledgedPublic) {}

    public record ReplyRequest(String content, String captchaToken) {}

    public record ModerationRequest(Long expectedModerationRevision) {}

    public record SubmissionResult(UUID conversationId, String status, String message, boolean pendingApproval) {}
}
