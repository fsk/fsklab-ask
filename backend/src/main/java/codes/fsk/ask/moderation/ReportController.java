package codes.fsk.ask.moderation;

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
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReportController {

    private static final Set<String> REASONS = Set.of("SPAM", "HARASSMENT", "HATE", "SEXUAL", "PERSONAL_INFO", "VIOLENCE", "OTHER");

    private final ReportRepository reports;
    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final ProfileRepository profiles;
    private final AnonymousSessionService anonymousSessions;
    private final CurrentUser currentUser;
    private final RateLimiter rateLimiter;
    private final AppProperties properties;
    private final ContentModerationService moderation;

    public ReportController(ReportRepository reports, ConversationRepository conversations, MessageRepository messages,
                            ProfileRepository profiles, AnonymousSessionService anonymousSessions, CurrentUser currentUser,
                            RateLimiter rateLimiter, AppProperties properties, ContentModerationService moderation) {
        this.reports = reports;
        this.conversations = conversations;
        this.messages = messages;
        this.profiles = profiles;
        this.anonymousSessions = anonymousSessions;
        this.currentUser = currentUser;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.moderation = moderation;
    }

    public record ReportRequest(UUID conversationId, UUID messageId, String reason, String details) {}

    @PostMapping("/api/public/reports")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String, String> report(@RequestBody ReportRequest request, HttpServletRequest httpRequest) {
        rateLimiter.check("report-ip", rateLimiter.clientKey(httpRequest), properties.rateLimit().reportsPerIpPerHour(), Duration.ofHours(1));
        if (request == null || request.conversationId() == null) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Bildirilecek konuşma belirtilmedi.");
        }
        if (request.reason() == null || !REASONS.contains(request.reason())) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Geçerli bir bildirim nedeni seç.");
        }
        Conversation conversation = conversations.findById(request.conversationId())
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        if (conversation.isDeleted()) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }

        Profile profile = profiles.findById(conversation.getProfileId()).orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        boolean owner = currentUser.userId().map(profile.getUserId()::equals).orElse(false);
        boolean sender = anonymousSessions.resolve(httpRequest)
                .map(session -> session.getId().equals(conversation.getAnonymousSessionId()))
                .orElse(false);
        if (!conversation.isPublished() && !owner && !sender && !currentUser.isAdmin()) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        if (request.messageId() != null) {
            Message message = messages.findById(request.messageId())
                    .orElseThrow(() -> ApiException.notFound("Mesaj bulunamadı."));
            if (!message.getConversationId().equals(conversation.getId())) {
                throw ApiException.badRequest("VALIDATION_ERROR", "Mesaj bu konuşmaya ait değil.");
            }
        }

        String reporterType = owner ? "OWNER" : sender ? "ANONYMOUS_SENDER" : currentUser.userId().isPresent() ? "USER" : "VISITOR";
        String details = moderation.cleanText(request.details(), 500, "Açıklama en fazla 500 karakter olabilir.");
        reports.save(new Report(conversation.getId(), request.messageId(), request.reason(), details, reporterType));
        return Map.of("message", "Bildirimin alındı. İncelediğimiz için teşekkürler.");
    }
}
