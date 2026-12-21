package codes.fsk.ask.analytics;

import java.time.Instant;
import java.util.UUID;

public final class AnalyticsDtos {

    private AnalyticsDtos() {}

    public record ShareRequest(String username, UUID conversationId, String shareType, String format, String theme,
                               String channel) {}

    public record NotificationView(UUID id, String type, String text, UUID conversationId, Instant createdAt,
                                   boolean read) {}
}
