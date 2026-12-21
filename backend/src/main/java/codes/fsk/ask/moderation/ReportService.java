package codes.fsk.ask.moderation;

import codes.fsk.ask.anonymous.AnonymousSession;
import codes.fsk.ask.anonymous.AnonymousSessionService;
import codes.fsk.ask.auth.CurrentUser;
import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.conversation.Conversation;
import codes.fsk.ask.conversation.ConversationRepository;
import codes.fsk.ask.conversation.Message;
import codes.fsk.ask.conversation.MessageRepository;
import codes.fsk.ask.profile.Profile;
import codes.fsk.ask.profile.ProfileRepository;
import codes.fsk.ask.security.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ReportService {

    private static final Set<String> REASONS = Set.of(
            "SPAM", "HARASSMENT", "HATE", "SEXUAL", "PERSONAL_INFO", "VIOLENCE", "OTHER");

    private final ReportRepository reports;
    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final ProfileRepository profiles;
    private final AnonymousSessionService anonymousSessions;
    private final CurrentUser currentUser;
    private final RateLimiter rateLimiter;
    private final AppProperties properties;
    private final ContentModerationService moderation;

    public record ReportRequest(UUID conversationId, UUID messageId, String reason, String details) {}

    @Transactional
    public Map<String, String> report(ReportRequest request, HttpServletRequest httpRequest) {
        String clientKey = rateLimiter.clientKey(httpRequest);
        int reportsPerIpPerHour = properties.rateLimit().reportsPerIpPerHour();
        rateLimiter.check("report-ip", clientKey, reportsPerIpPerHour, Duration.ofHours(1));
        boolean conversationMissing = request == null || request.conversationId() == null;
        if (conversationMissing) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Bildirilecek konuşma belirtilmedi.");
        }
        boolean invalidReason = request.reason() == null || !REASONS.contains(request.reason());
        if (invalidReason) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Geçerli bir bildirim nedeni seç.");
        }
        Conversation conversation = conversations.findById(request.conversationId())
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        if (conversation.isDeleted()) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }

        Profile profile = profiles.findById(conversation.getProfileId())
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        Optional<UUID> userId = currentUser.userId();
        boolean owner = userId.map(profile.getUserId()::equals).orElse(false);
        Optional<AnonymousSession> session = anonymousSessions.resolve(httpRequest);
        boolean sender = session
                .map(existing -> existing.getId().equals(conversation.getAnonymousSessionId()))
                .orElse(false);
        boolean hiddenFromViewer = !conversation.isPublished() && !owner && !sender && !currentUser.isAdmin();
        if (hiddenFromViewer) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        if (request.messageId() != null) {
            Message message = messages.findById(request.messageId())
                    .orElseThrow(() -> ApiException.notFound("Mesaj bulunamadı."));
            boolean belongsToConversation = message.getConversationId().equals(conversation.getId());
            if (!belongsToConversation) {
                throw ApiException.badRequest("VALIDATION_ERROR", "Mesaj bu konuşmaya ait değil.");
            }
        }

        String reporterType = reporterType(owner, sender);
        String details = moderation.cleanText(request.details(), 500, "Açıklama en fazla 500 karakter olabilir.");
        Report report = new Report(conversation.getId(), request.messageId(), request.reason(), details, reporterType);
        reports.save(report);
        return Map.of("message", "Bildirimin alındı. İncelediğimiz için teşekkürler.");
    }

    private String reporterType(boolean owner, boolean sender) {
        if (owner) {
            return "OWNER";
        }
        if (sender) {
            return "ANONYMOUS_SENDER";
        }
        boolean loggedIn = currentUser.userId().isPresent();
        return loggedIn ? "USER" : "VISITOR";
    }
}
