package codes.fsk.ask.analytics;

import codes.fsk.ask.analytics.AnalyticsDtos.NotificationView;
import codes.fsk.ask.analytics.AnalyticsDtos.ShareRequest;
import codes.fsk.ask.analytics.AnalyticsEntities.ShareEvent;
import codes.fsk.ask.analytics.AnalyticsRepositories.ProfileViewRepository;
import codes.fsk.ask.analytics.AnalyticsRepositories.ShareEventRepository;
import codes.fsk.ask.anonymous.AnonymousSession;
import codes.fsk.ask.anonymous.AnonymousSessionService;
import codes.fsk.ask.auth.CurrentUser;
import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.conversation.Conversation;
import codes.fsk.ask.conversation.ConversationRepository;
import codes.fsk.ask.conversation.ConversationService;
import codes.fsk.ask.moderation.BlockedSenderRepository;
import codes.fsk.ask.notification.Notification;
import codes.fsk.ask.notification.NotificationRepository;
import codes.fsk.ask.profile.Profile;
import codes.fsk.ask.profile.ProfileRepository;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AnalyticsService {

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
    private final ConversationService conversationService;
    private final BlockedSenderRepository blocked;
    private final NotificationRepository notifications;
    private final AnonymousSessionService anonymousSessions;
    private final CurrentUser currentUser;
    private final RateLimiter rateLimiter;
    private final AppProperties properties;
    private final ProfileRepository profileRepository;

    @Transactional
    public void view(String username, HttpServletRequest request) {
        Profile profile = profiles.requirePublic(username);
        Optional<UUID> userId = currentUser.userId();
        boolean ownProfile = userId.map(profile.getUserId()::equals).orElse(false);
        if (ownProfile) {
            return;
        }
        String ipKey = rateLimiter.clientKey(request);
        int viewsPerIpPerMinute = properties.rateLimit().viewsPerIpPerMinute();
        boolean allowed = rateLimiter.tryAcquire("view-ip", ipKey, viewsPerIpPerMinute, Duration.ofMinutes(1));
        if (!allowed) {
            return;
        }
        Optional<AnonymousSession> session = anonymousSessions.resolve(request);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String anonymousViewer = "i:" + ipKey + ":" + today;
        String viewer = session
                .map(existing -> "s:" + existing.getId())
                .orElse(anonymousViewer);
        String hmacSecret = properties.hmacSecret();
        String hash = CryptoUtils.hmacSha256(hmacSecret, "view:" + viewer);
        UUID viewId = UUID.randomUUID();
        UUID profileId = profile.getId();
        Instant now = Instant.now();
        views.insertIfAbsent(viewId, profileId, hash, today, now);
    }

    @Transactional
    public void share(ShareRequest request, HttpServletRequest httpRequest) {
        String clientKey = rateLimiter.clientKey(httpRequest);
        rateLimiter.check("share-ip", clientKey, 120, Duration.ofHours(1));
        boolean invalidShareType = request == null
                || request.shareType() == null
                || !SHARE_TYPES.contains(request.shareType());
        if (invalidShareType) {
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
        String format = allowedValue(request.format(), FORMATS);
        String theme = allowedValue(request.theme(), THEMES);
        String channel = allowedValue(request.channel(), CHANNELS);
        ShareEvent shareEvent = new ShareEvent(profile.getId(), conversationId, request.shareType(), format, theme, channel);
        shares.save(shareEvent);
    }

    private String allowedValue(String value, Set<String> allowed) {
        boolean accepted = value != null && allowed.contains(value);
        return accepted ? value : null;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> ownerStats() {
        UUID userId = currentUser.requireUserId();
        Profile profile = profiles.requireByUser(userId);
        UUID id = profile.getId();

        long totalProfileViews = views.countByProfileId(id);
        long totalReceivedConversations = conversations.countByProfileIdAndStatusNot(id, Conversation.DELETED);
        long totalPublishedConversations = conversations.countByProfileIdAndStatus(id, Conversation.PUBLISHED);
        long totalAnsweredConversations =
                conversations.countByProfileIdAndOwnerRepliedAndStatusNot(id, true, Conversation.DELETED);
        long totalShareActions = shares.countByProfileId(id);
        long pendingConversations = conversations.countPendingForProfile(id);
        long hiddenConversations = conversations.countByProfileIdAndStatus(id, Conversation.HIDDEN);
        long blockedSenders = blocked.countByProfileId(id);
        long unreadNotifications = notifications.countByUserIdAndReadAtIsNull(profile.getUserId());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalProfileViews", totalProfileViews);
        result.put("totalReceivedConversations", totalReceivedConversations);
        result.put("totalPublishedConversations", totalPublishedConversations);
        result.put("totalAnsweredConversations", totalAnsweredConversations);
        result.put("totalShareActions", totalShareActions);
        result.put("pendingConversations", pendingConversations);
        result.put("hiddenConversations", hiddenConversations);
        result.put("blockedSenders", blockedSenders);
        result.put("unreadNotifications", unreadNotifications);

        List<Map<String, Object>> daily = new ArrayList<>();
        Instant since14 = Instant.now().minus(14, ChronoUnit.DAYS);
        for (Object[] row : views.dailyForProfile(id, since14)) {
            String day = String.valueOf(row[0]);
            long count = ((Number) row[1]).longValue();
            daily.add(Map.of("day", day, "count", count));
        }
        result.put("viewsLast14Days", daily);
        return result;
    }

    @Transactional(readOnly = true)
    public List<NotificationView> notifications() {
        UUID userId = currentUser.requireUserId();
        PageRequest page = PageRequest.of(0, 30);
        return notifications.findByUserIdOrderByCreatedAtDesc(userId, page).stream()
                .map(this::notificationView)
                .toList();
    }

    @Transactional
    public void readNotifications() {
        UUID userId = currentUser.requireUserId();
        Instant now = Instant.now();
        notifications.markAllRead(userId, now);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> blockedSenders() {
        UUID userId = currentUser.requireUserId();
        Profile profile = profiles.requireByUser(userId);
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

    @Transactional
    public void unblock(UUID id) {
        UUID userId = currentUser.requireUserId();
        Profile profile = profiles.requireByUser(userId);
        UUID ownerId = profile.getUserId();
        conversationService.unblockSenderById(ownerId, id);
    }

    private NotificationView notificationView(Notification notification) {
        String text = switch (notification.getType()) {
            case "NEW_CONVERSATION" -> "Yeni bir anonim mesaj aldın.";
            case "ANONYMOUS_REPLY" -> "Anonim gönderici konuşmaya yanıt verdi.";
            case "REPORT_RECEIVED" -> "Bir konuşma bildirildi.";
            default -> "Yeni bildirim.";
        };
        boolean read = notification.getReadAt() != null;
        return new NotificationView(notification.getId(), notification.getType(), text,
                notification.getConversationId(), notification.getCreatedAt(), read);
    }
}
