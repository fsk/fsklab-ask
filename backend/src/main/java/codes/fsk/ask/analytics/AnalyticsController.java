package codes.fsk.ask.analytics;

import codes.fsk.ask.analytics.AnalyticsEntities.ProfileView;
import codes.fsk.ask.analytics.AnalyticsEntities.ShareEvent;
import codes.fsk.ask.analytics.AnalyticsRepositories.ProfileViewRepository;
import codes.fsk.ask.analytics.AnalyticsRepositories.ShareEventRepository;
import codes.fsk.ask.anonymous.AnonymousSessionService;
import codes.fsk.ask.auth.CurrentUser;
import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.conversation.Conversation;
import codes.fsk.ask.conversation.ConversationRepository;
import codes.fsk.ask.moderation.BlockedSenderRepository;
import codes.fsk.ask.notification.Notification;
import codes.fsk.ask.notification.NotificationRepository;
import codes.fsk.ask.profile.Profile;
import codes.fsk.ask.profile.ProfileService;
import codes.fsk.ask.security.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AnalyticsController {

    private static final Set<String> SHARE_TYPES = Set.of(
            "PROFILE_INVITATION", "QUESTION", "QUESTION_ANSWER", "SELECTED_MESSAGES", "CONVERSATION");
    private static final Set<String> FORMATS = Set.of(
            "INSTAGRAM_STORY", "INSTAGRAM_POST", "THREADS", "X", "WHATSAPP_STATUS");
    private static final Set<String> THEMES = Set.of(
            "MINIMAL_LIGHT", "MIDNIGHT_DARK", "PASTEL_GRADIENT", "RETRO", "NEWSPAPER");
    private static final Set<String> CHANNELS = Set.of(
            "WEB_SHARE", "DOWNLOAD", "COPY_LINK", "COPY_TEXT", "X_INTENT", "INSTAGRAM", "THREADS", "WHATSAPP");

    private final ProfileViewRepository views;
    private final ShareEventRepository shares;
    private final ProfileService profiles;
    private final ConversationRepository conversations;
    private final BlockedSenderRepository blocked;
    private final NotificationRepository notifications;
    private final AnonymousSessionService anonymousSessions;
    private final CurrentUser currentUser;
    private final RateLimiter rateLimiter;
    private final AppProperties properties;
    private final codes.fsk.ask.profile.ProfileRepository profileRepository;

    public AnalyticsController(ProfileViewRepository views, ShareEventRepository shares, ProfileService profiles,
                               ConversationRepository conversations, BlockedSenderRepository blocked,
                               NotificationRepository notifications, AnonymousSessionService anonymousSessions,
                               CurrentUser currentUser, RateLimiter rateLimiter, AppProperties properties,
                               codes.fsk.ask.profile.ProfileRepository profileRepository) {
        this.profileRepository = profileRepository;
        this.views = views;
        this.shares = shares;
        this.profiles = profiles;
        this.conversations = conversations;
        this.blocked = blocked;
        this.notifications = notifications;
        this.anonymousSessions = anonymousSessions;
        this.currentUser = currentUser;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
    }

    public record ShareRequest(String username, UUID conversationId, String shareType, String format, String theme, String channel) {}

    public record NotificationView(UUID id, String type, String text, UUID conversationId, Instant createdAt, boolean read) {}

    @PostMapping("/api/public/profiles/{username}/views")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void view(@PathVariable String username, HttpServletRequest request) {
        Profile profile = profiles.requirePublic(username);
        if (currentUser.userId().map(profile.getUserId()::equals).orElse(false)) {
            return;
        }
        String ipKey = rateLimiter.clientKey(request);
        if (!rateLimiter.tryAcquire("view-ip", ipKey, properties.rateLimit().viewsPerIpPerMinute(), Duration.ofMinutes(1))) {
            return;
        }
        String viewer = anonymousSessions.resolve(request)
                .map(session -> "s:" + session.getId())
                .orElseGet(() -> "i:" + ipKey + ":" + LocalDate.now(ZoneOffset.UTC));
        String hash = CryptoUtils.hmacSha256(properties.hmacSecret(), "view:" + viewer);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (views.existsByProfileIdAndViewerHashAndViewedOn(profile.getId(), hash, today)) {
            return;
        }
        try {
            views.saveAndFlush(new ProfileView(profile.getId(), hash, today));
        } catch (DataIntegrityViolationException ignored) {
            // Duplicate daily view from concurrent requests.
        }
    }

    @PostMapping("/api/analytics/shares")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void share(@RequestBody ShareRequest request, HttpServletRequest httpRequest) {
        rateLimiter.check("share-ip", rateLimiter.clientKey(httpRequest), 120, Duration.ofHours(1));
        if (request == null || request.shareType() == null || !SHARE_TYPES.contains(request.shareType())) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Geçersiz paylaşım türü.");
        }
        Profile profile = null;
        UUID conversationId = null;
        if (request.conversationId() != null) {
            Conversation conversation = conversations.findById(request.conversationId())
                    .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
            if (!conversation.isPublished()) {
                throw ApiException.notFound("Konuşma bulunamadı.");
            }
            conversationId = conversation.getId();
            profile = profileRepository.findById(conversation.getProfileId())
                    .orElseThrow(() -> ApiException.notFound("Profil bulunamadı."));
        } else if (request.username() != null) {
            profile = profiles.requirePublic(request.username());
        } else {
            throw ApiException.badRequest("VALIDATION_ERROR", "Paylaşım hedefi belirtilmedi.");
        }
        String format = request.format() != null && FORMATS.contains(request.format()) ? request.format() : null;
        String theme = request.theme() != null && THEMES.contains(request.theme()) ? request.theme() : null;
        String channel = request.channel() != null && CHANNELS.contains(request.channel()) ? request.channel() : null;
        shares.save(new ShareEvent(profile.getId(), conversationId, request.shareType(), format, theme, channel));
    }

    @GetMapping("/api/owner/stats")
    @Transactional(readOnly = true)
    public Map<String, Object> ownerStats() {
        Profile profile = profiles.requireByUser(currentUser.requireUserId());
        UUID id = profile.getId();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalProfileViews", views.countByProfileId(id));
        result.put("totalReceivedConversations", conversations.countByProfileIdAndStatusNot(id, Conversation.DELETED));
        result.put("totalPublishedConversations", conversations.countByProfileIdAndStatus(id, Conversation.PUBLISHED));
        result.put("totalAnsweredConversations", conversations.countByProfileIdAndOwnerRepliedAndStatusNot(id, true, Conversation.DELETED));
        result.put("totalShareActions", shares.countByProfileId(id));
        result.put("pendingConversations", conversations.countPendingForProfile(id));
        result.put("hiddenConversations", conversations.countByProfileIdAndStatus(id, Conversation.HIDDEN));
        result.put("blockedSenders", blocked.countByProfileId(id));
        result.put("unreadNotifications", notifications.countByUserIdAndReadAtIsNull(profile.getUserId()));

        List<Map<String, Object>> daily = new ArrayList<>();
        for (Object[] row : views.dailyForProfile(id, Instant.now().minus(14, ChronoUnit.DAYS))) {
            daily.add(Map.of("day", String.valueOf(row[0]), "count", ((Number) row[1]).longValue()));
        }
        result.put("viewsLast14Days", daily);
        return result;
    }

    @GetMapping("/api/owner/notifications")
    @Transactional(readOnly = true)
    public List<NotificationView> notifications() {
        UUID userId = currentUser.requireUserId();
        return notifications.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, 30)).stream()
                .map(this::notificationView)
                .toList();
    }

    @PostMapping("/api/owner/notifications/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void readNotifications() {
        notifications.markAllRead(currentUser.requireUserId(), Instant.now());
    }

    @GetMapping("/api/owner/blocked-senders")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> blockedSenders() {
        Profile profile = profiles.requireByUser(currentUser.requireUserId());
        return blocked.findByProfileIdOrderByCreatedAtDesc(profile.getId()).stream()
                .map(item -> {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("id", item.getId());
                    map.put("sourceConversationId", item.getSourceConversationId());
                    map.put("createdAt", item.getCreatedAt());
                    return map;
                })
                .toList();
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/api/owner/blocked-senders/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void unblock(@PathVariable UUID id) {
        Profile profile = profiles.requireByUser(currentUser.requireUserId());
        blocked.findByIdAndProfileId(id, profile.getId()).ifPresent(blocked::delete);
    }

    private NotificationView notificationView(Notification notification) {
        String text = switch (notification.getType()) {
            case "NEW_CONVERSATION" -> "Yeni bir anonim mesaj aldın.";
            case "ANONYMOUS_REPLY" -> "Anonim gönderici konuşmaya yanıt verdi.";
            case "REPORT_RECEIVED" -> "Bir konuşma bildirildi.";
            default -> "Yeni bildirim.";
        };
        return new NotificationView(notification.getId(), notification.getType(), text,
                notification.getConversationId(), notification.getCreatedAt(), notification.getReadAt() != null);
    }
}
