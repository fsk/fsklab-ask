package codes.fsk.ask.conversation;

import codes.fsk.ask.anonymous.AnonymousSession;
import codes.fsk.ask.anonymous.AnonymousSessionService;
import codes.fsk.ask.auth.CurrentUser;
import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.conversation.ConversationDtos.ConversationView;
import codes.fsk.ask.conversation.ConversationDtos.MessageView;
import codes.fsk.ask.conversation.ConversationDtos.Page;
import codes.fsk.ask.conversation.ConversationDtos.ProfileSummary;
import codes.fsk.ask.conversation.ConversationDtos.ReplyRequest;
import codes.fsk.ask.conversation.ConversationDtos.SubmissionResult;
import codes.fsk.ask.conversation.ConversationDtos.SubmitRequest;
import codes.fsk.ask.conversation.ConversationDtos.Viewer;
import codes.fsk.ask.moderation.BlockedSender;
import codes.fsk.ask.moderation.BlockedSenderRepository;
import codes.fsk.ask.moderation.ContentModerationService;
import codes.fsk.ask.notification.Notification;
import codes.fsk.ask.notification.NotificationRepository;
import codes.fsk.ask.profile.Profile;
import codes.fsk.ask.profile.ProfileRepository;
import codes.fsk.ask.profile.ProfileService;
import codes.fsk.ask.profile.ProfileSettings;
import codes.fsk.ask.security.CaptchaService;
import codes.fsk.ask.security.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConversationService {

    public static final Map<String, String> CATEGORIES = new LinkedHashMap<>();

    static {
        CATEGORIES.put("SORU", "Soru");
        CATEGORIES.put("ITIRAF", "İtiraf");
        CATEGORIES.put("ILK_IZLENIM", "İlk izlenim");
        CATEGORIES.put("ELESTIRI", "Eleştiri");
        CATEGORIES.put("UC_KELIME", "Üç kelime");
        CATEGORIES.put("MEKTUP", "Mektup");
        CATEGORIES.put("SARKI_ONERISI", "Şarkı önerisi");
        CATEGORIES.put("DIGER", "Diğer");
    }

    private static final Set<String> PUBLIC_FILTERS = Set.of("ALL", "ANSWERED", "UNANSWERED");
    private static final Set<String> OWNER_FILTERS = Set.of("ALL", "PENDING", "PUBLISHED", "ANSWERED", "HIDDEN");

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final ProfileRepository profiles;
    private final ProfileService profileService;
    private final AnonymousSessionService anonymousSessions;
    private final BlockedSenderRepository blockedSenders;
    private final NotificationRepository notifications;
    private final ContentModerationService moderation;
    private final RateLimiter rateLimiter;
    private final CaptchaService captcha;
    private final CurrentUser currentUser;
    private final AppProperties properties;

    public ConversationService(ConversationRepository conversations, MessageRepository messages,
                               ProfileRepository profiles, ProfileService profileService,
                               AnonymousSessionService anonymousSessions, BlockedSenderRepository blockedSenders,
                               NotificationRepository notifications, ContentModerationService moderation,
                               RateLimiter rateLimiter, CaptchaService captcha, CurrentUser currentUser,
                               AppProperties properties) {
        this.conversations = conversations;
        this.messages = messages;
        this.profiles = profiles;
        this.profileService = profileService;
        this.anonymousSessions = anonymousSessions;
        this.blockedSenders = blockedSenders;
        this.notifications = notifications;
        this.moderation = moderation;
        this.rateLimiter = rateLimiter;
        this.captcha = captcha;
        this.currentUser = currentUser;
        this.properties = properties;
    }

    @Transactional
    public SubmissionResult submit(String username, SubmitRequest request, HttpServletRequest httpRequest,
                                   HttpServletResponse httpResponse) {
        Profile profile = profileService.requirePublic(username);
        ProfileSettings settings = profileService.settingsFor(profile);
        if (!settings.isAnonymousMessagesEnabled()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "MESSAGES_DISABLED",
                    "Bu profil şu anda anonim mesaj kabul etmiyor.");
        }
        if (request == null || request.acknowledgedPublic() == null || !request.acknowledgedPublic()) {
            throw ApiException.badRequest("ACKNOWLEDGEMENT_REQUIRED",
                    "Göndermeden önce mesajının herkese açık görünebileceğini onaylamalısın.");
        }
        // Mesaj kategorileri kullanılmıyor. Veritabanı kısıtı için dahili bir değer saklanır.
        String category = "DIGER";
        String content = moderation.cleanMessage(request.content());
        if (isOwner(profile)) {
            throw ApiException.badRequest("OWN_PROFILE", "Kendi profiline anonim mesaj gönderemezsin.");
        }

        enforceAnonymousRateLimit(httpRequest, anonymousSessions.resolve(httpRequest).map(s -> s.getId().toString()).orElse(null));
        AnonymousSession session = anonymousSessions.resolveOrCreate(httpRequest, httpResponse);
        ensureNotBlocked(profile, session);

        boolean flagged = moderation.containsProfanity(content);
        boolean spam = moderation.looksLikeSpam(content);
        if (flagged && moderation.rejectProfanity()) {
            throw ApiException.badRequest("CONTENT_REJECTED", "Mesajın uygunsuz ifadeler içerdiği için gönderilemedi.");
        }
        Instant duplicateSince = Instant.now().minus(Duration.ofMinutes(Math.max(1, properties.moderation().spamDuplicateWindowMinutes())));
        if (messages.countRecentDuplicates(session.getId(), profile.getId(), content, duplicateSince) > 0) {
            throw ApiException.conflict("DUPLICATE_MESSAGE", "Aynı mesajı kısa süre önce gönderdin.");
        }

        int recent = rateLimiter.count("msg-ip", rateLimiter.clientKey(httpRequest), Duration.ofHours(1));
        boolean suspicious = spam || recent >= properties.captcha().suspiciousThreshold();
        captcha.verifyIfRequired(request.captchaToken(), suspicious);

        boolean autoApprove = settings.autoApprovesMessages() && !flagged && !spam;
        Conversation conversation = conversations.save(new Conversation(profile.getId(), session.getId(), category));
        Message message = messages.save(new Message(conversation.getId(), Message.ANONYMOUS, content,
                autoApprove ? Message.APPROVED : Message.PENDING, flagged || spam, 0));

        if (autoApprove && !ProfileSettings.ANSWERED_ONLY.equals(settings.getVisibilityMode())) {
            conversation.setStatus(Conversation.PUBLISHED);
        } else {
            conversation.setStatus(Conversation.PENDING);
        }
        conversations.save(conversation);
        notifications.save(new Notification(profile.getUserId(), "NEW_CONVERSATION", conversation.getId()));

        boolean pending = !message.isApproved() || !conversation.isPublished();
        String text = conversation.isPublished()
                ? "Mesajın gönderildi ve profilde yayınlandı."
                : "Mesajın gönderildi. Profil sahibi onayladığında yayınlanabilir.";
        return new SubmissionResult(conversation.getId(), conversation.getStatus(), text, pending);
    }

    @Transactional(readOnly = true)
    public Page<ConversationView> publicFeed(String username, String filter, String cursor, int limit,
                                             HttpServletRequest request) {
        Profile profile = profileService.requirePublic(username);
        String selected = filter == null || filter.isBlank() ? "ALL" : filter.toUpperCase();
        if (!PUBLIC_FILTERS.contains(selected)) {
            throw ApiException.badRequest("INVALID_FILTER", "Geçersiz filtre.");
        }
        int size = clamp(limit);
        CursorCodec.Cursor decoded = CursorCodec.decode(cursor);
        List<Conversation> found = conversations.findPublicFeed(
                profile.getId(), selected, decoded != null,
                decoded != null && decoded.pinned(),
                decoded == null ? Instant.EPOCH : decoded.time(),
                decoded == null ? new UUID(0, 0) : decoded.id(),
                PageRequest.of(0, size + 1));
        return page(found, size, profile, ViewerContext.publicOnly(request), true);
    }

    @Transactional(readOnly = true)
    public Page<ConversationView> ownerFeed(UUID userId, String status, String cursor, int limit) {
        Profile profile = profileService.requireByUser(userId);
        String selected = status == null || status.isBlank() ? "ALL" : status.toUpperCase();
        if (!OWNER_FILTERS.contains(selected)) {
            throw ApiException.badRequest("INVALID_FILTER", "Geçersiz filtre.");
        }
        int size = clamp(limit);
        CursorCodec.Cursor decoded = CursorCodec.decode(cursor);
        List<Conversation> found = conversations.findOwnerFeed(
                profile.getId(), selected, decoded != null,
                decoded != null && decoded.pinned(),
                decoded == null ? Instant.EPOCH : decoded.time(),
                decoded == null ? new UUID(0, 0) : decoded.id(),
                PageRequest.of(0, size + 1));
        return page(found, size, profile, ViewerContext.owner(), true);
    }

    @Transactional(readOnly = true)
    public Page<ConversationView> anonymousInbox(String cursor, int limit, HttpServletRequest request) {
        Optional<AnonymousSession> session = anonymousSessions.resolve(request);
        if (session.isEmpty()) {
            return new Page<>(List.of(), null, false);
        }
        int size = clamp(limit);
        CursorCodec.Cursor decoded = CursorCodec.decode(cursor);
        List<Conversation> found = conversations.findAnonymousInbox(
                session.get().getId(), decoded != null,
                decoded == null ? Instant.EPOCH : decoded.time(),
                decoded == null ? new UUID(0, 0) : decoded.id(),
                PageRequest.of(0, size + 1));
        boolean hasMore = found.size() > size;
        List<Conversation> items = hasMore ? found.subList(0, size) : found;
        Map<UUID, Profile> profileMap = profiles.findAllById(items.stream().map(Conversation::getProfileId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Profile::getId, p -> p));
        Map<UUID, List<Message>> messageMap = messagesFor(items);
        ViewerContext context = new ViewerContext(currentUser.userId().orElse(null), session.get().getId(), false, currentUser.isAdmin());
        List<ConversationView> views = new ArrayList<>();
        for (Conversation conversation : items) {
            Profile profile = profileMap.get(conversation.getProfileId());
            if (profile == null) {
                continue;
            }
            views.add(toView(conversation, profile, messageMap.getOrDefault(conversation.getId(), List.of()), context));
        }
        String next = null;
        if (hasMore && !items.isEmpty()) {
            Conversation last = items.get(items.size() - 1);
            next = CursorCodec.encode(false, last.getLastActivityAt(), last.getId());
        }
        return new Page<>(views, next, hasMore);
    }

    @Transactional(readOnly = true)
    public ConversationView get(UUID id, HttpServletRequest request) {
        Conversation conversation = conversations.findById(id)
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        if (conversation.isDeleted()) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        Profile profile = profiles.findById(conversation.getProfileId())
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        ViewerContext context = context(profile, request);
        boolean participant = context.isOwner(profile) || context.isSender(conversation);
        if (!conversation.isPublished() && !participant && !context.admin()) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        return toView(conversation, profile, messages.findByConversationIdOrderByPositionAsc(id), context);
    }

    @Transactional
    public ConversationView reply(UUID id, ReplyRequest request, HttpServletRequest httpRequest,
                                  HttpServletResponse httpResponse) {
        Conversation conversation = lockConversation(id);
        Profile profile = profiles.findById(conversation.getProfileId())
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        ViewerContext context = context(profile, httpRequest);
        boolean owner = context.isOwner(profile);
        boolean sender = context.isSender(conversation);

        if (!owner && !sender) {
            throw ApiException.forbidden("Bu konuşmaya yalnızca profil sahibi ve mesajı gönderen anonim kişi yanıt verebilir.");
        }
        if (conversation.isClosed()) {
            throw ApiException.conflict("CONVERSATION_CLOSED", "Bu konuşma sonlandırıldı. Yeni yanıt gönderilemez.");
        }

        String content = moderation.cleanMessage(request == null ? null : request.content());
        List<Message> existing = messages.findByConversationIdOrderByPositionAsc(id);
        int position = existing.isEmpty() ? 0 : existing.get(existing.size() - 1).getPosition() + 1;

        if (owner) {
            rateLimiter.check("owner-reply", profile.getUserId().toString(), 120, Duration.ofHours(1));
            if (existing.stream().anyMatch(m -> m.isAnonymous() && m.isPending())) {
                existing.stream().filter(m -> m.isAnonymous() && m.isPending()).forEach(Message::approve);
                messages.saveAll(existing);
            }
            messages.save(new Message(id, Message.OWNER, content, Message.APPROVED, false, position));
            conversation.markOwnerReplied();
            if (!conversation.isHidden()) {
                conversation.setStatus(Conversation.PUBLISHED);
            }
        } else {
            ProfileSettings settings = profileService.settingsFor(profile);
            if (!settings.isAnonymousMessagesEnabled()) {
                throw new ApiException(HttpStatus.FORBIDDEN, "MESSAGES_DISABLED",
                        "Bu profil şu anda anonim mesaj kabul etmiyor.");
            }
            AnonymousSession session = anonymousSessions.resolve(httpRequest)
                    .orElseThrow(() -> ApiException.forbidden("Anonim oturumun bulunamadı."));
            ensureNotBlocked(profile, session);
            boolean ownerHasAnswered = existing.stream().anyMatch(m -> Message.OWNER.equals(m.getSenderType()));
            if (!ownerHasAnswered) {
                throw ApiException.conflict("AWAITING_OWNER", "Profil sahibi yanıt vermeden yeni mesaj gönderemezsin.");
            }
            Message last = existing.get(existing.size() - 1);
            if (Message.ANONYMOUS.equals(last.getSenderType()) && !Message.REJECTED.equals(last.getModerationStatus())) {
                throw ApiException.conflict("AWAITING_OWNER", "Profil sahibinin yanıtını beklemelisin.");
            }
            enforceAnonymousRateLimit(httpRequest, session.getId().toString());
            boolean flagged = moderation.containsProfanity(content);
            boolean spam = moderation.looksLikeSpam(content);
            if (flagged && moderation.rejectProfanity()) {
                throw ApiException.badRequest("CONTENT_REJECTED", "Mesajın uygunsuz ifadeler içerdiği için gönderilemedi.");
            }
            Instant duplicateSince = Instant.now().minus(Duration.ofMinutes(Math.max(1, properties.moderation().spamDuplicateWindowMinutes())));
            if (messages.countRecentDuplicates(session.getId(), profile.getId(), content, duplicateSince) > 0) {
                throw ApiException.conflict("DUPLICATE_MESSAGE", "Aynı mesajı kısa süre önce gönderdin.");
            }
            int recent = rateLimiter.count("msg-ip", rateLimiter.clientKey(httpRequest), Duration.ofHours(1));
            captcha.verifyIfRequired(request == null ? null : request.captchaToken(), spam || recent >= properties.captcha().suspiciousThreshold());

            boolean autoApprove = settings.autoApprovesMessages() && !flagged && !spam;
            messages.save(new Message(id, Message.ANONYMOUS, content, autoApprove ? Message.APPROVED : Message.PENDING,
                    flagged || spam, position));
            notifications.save(new Notification(profile.getUserId(), "ANONYMOUS_REPLY", id));
            anonymousSessions.refreshCookieIfPresent(httpRequest, httpResponse);
        }
        conversation.touchActivity();
        conversations.save(conversation);
        return toView(conversation, profile, messages.findByConversationIdOrderByPositionAsc(id), context(profile, httpRequest));
    }

    @Transactional
    public ConversationView end(UUID id, HttpServletRequest request) {
        Conversation conversation = lockConversation(id);
        Profile profile = profiles.findById(conversation.getProfileId())
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        ViewerContext context = context(profile, request);
        if (context.isOwner(profile)) {
            conversation.close("OWNER");
        } else if (context.isSender(conversation)) {
            conversation.close("ANONYMOUS");
        } else {
            throw ApiException.forbidden("Bu konuşmayı yalnızca katılımcılar sonlandırabilir.");
        }
        conversations.save(conversation);
        return toView(conversation, profile, messages.findByConversationIdOrderByPositionAsc(id), context);
    }

    @Transactional
    public ConversationView approve(UUID userId, UUID id) {
        Conversation conversation = ownedConversation(userId, id);
        List<Message> all = messages.findByConversationIdOrderByPositionAsc(id);
        all.stream().filter(Message::isPending).forEach(Message::approve);
        messages.saveAll(all);
        Profile profile = profileService.requireByUser(userId);
        ProfileSettings settings = profileService.settingsFor(profile);
        if (!conversation.isHidden()) {
            boolean answered = all.stream().anyMatch(m -> Message.OWNER.equals(m.getSenderType()) && m.isApproved());
            if (!ProfileSettings.ANSWERED_ONLY.equals(settings.getVisibilityMode()) || answered) {
                conversation.setStatus(Conversation.PUBLISHED);
            }
        }
        conversations.save(conversation);
        return ownerView(conversation, profile);
    }

    @Transactional
    public ConversationView approveMessage(UUID userId, UUID messageId) {
        Message message = messages.findById(messageId).orElseThrow(() -> ApiException.notFound("Mesaj bulunamadı."));
        Conversation conversation = ownedConversation(userId, message.getConversationId());
        message.approve();
        messages.save(message);
        Profile profile = profileService.requireByUser(userId);
        refreshPublication(conversation, profile);
        return ownerView(conversation, profile);
    }

    @Transactional
    public ConversationView rejectMessage(UUID userId, UUID messageId) {
        Message message = messages.findById(messageId).orElseThrow(() -> ApiException.notFound("Mesaj bulunamadı."));
        if (Message.OWNER.equals(message.getSenderType())) {
            throw ApiException.badRequest("INVALID_ACTION", "Kendi yanıtını reddedemezsin.");
        }
        Conversation conversation = ownedConversation(userId, message.getConversationId());
        message.reject();
        messages.save(message);
        Profile profile = profileService.requireByUser(userId);
        return ownerView(conversation, profile);
    }

    @Transactional
    public ConversationView hide(UUID userId, UUID id) {
        Conversation conversation = ownedConversation(userId, id);
        conversation.setStatus(Conversation.HIDDEN);
        conversations.save(conversation);
        return ownerView(conversation, profileService.requireByUser(userId));
    }

    @Transactional
    public ConversationView unhide(UUID userId, UUID id) {
        Conversation conversation = ownedConversation(userId, id);
        Profile profile = profileService.requireByUser(userId);
        conversation.setStatus(Conversation.PENDING);
        refreshPublication(conversation, profile);
        conversations.save(conversation);
        return ownerView(conversation, profile);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        Conversation conversation = ownedConversation(userId, id);
        conversation.setStatus(Conversation.DELETED);
        conversation.close("OWNER");
        conversations.save(conversation);
    }

    @Transactional
    public ConversationView pin(UUID userId, UUID id, boolean pinned) {
        Conversation conversation = ownedConversation(userId, id);
        if (pinned && !conversation.isPublished()) {
            throw ApiException.badRequest("NOT_PUBLISHED", "Yalnızca yayınlanmış konuşmalar sabitlenebilir.");
        }
        conversation.setPinned(pinned);
        conversations.save(conversation);
        return ownerView(conversation, profileService.requireByUser(userId));
    }

    @Transactional
    public ConversationView blockSender(UUID userId, UUID id) {
        Conversation conversation = ownedConversation(userId, id);
        if (!blockedSenders.existsByProfileIdAndAnonymousSessionId(conversation.getProfileId(), conversation.getAnonymousSessionId())) {
            blockedSenders.save(new BlockedSender(conversation.getProfileId(), conversation.getAnonymousSessionId(), conversation.getId()));
        }
        return ownerView(conversation, profileService.requireByUser(userId));
    }

    @Transactional
    public ConversationView unblockSender(UUID userId, UUID id) {
        Conversation conversation = ownedConversation(userId, id);
        blockedSenders.findByProfileIdAndAnonymousSessionId(conversation.getProfileId(), conversation.getAnonymousSessionId())
                .ifPresent(blockedSenders::delete);
        return ownerView(conversation, profileService.requireByUser(userId));
    }

    @Transactional
    public void adminHide(UUID id) {
        Conversation conversation = conversations.findById(id).orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        if (!conversation.isDeleted()) {
            conversation.setStatus(Conversation.HIDDEN);
            conversations.save(conversation);
        }
    }

    @Transactional(readOnly = true)
    public ConversationView adminView(UUID id) {
        Conversation conversation = conversations.findById(id).orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        Profile profile = profiles.findById(conversation.getProfileId()).orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        return toView(conversation, profile, messages.findByConversationIdOrderByPositionAsc(id),
                new ViewerContext(null, null, false, true));
    }

    public boolean isPubliclyVisible(Conversation conversation) {
        return conversation.isPublished();
    }

    private void refreshPublication(Conversation conversation, Profile profile) {
        if (conversation.isHidden() || conversation.isDeleted()) {
            return;
        }
        ProfileSettings settings = profileService.settingsFor(profile);
        List<Message> all = messages.findByConversationIdOrderByPositionAsc(conversation.getId());
        boolean initialApproved = all.stream().anyMatch(m -> m.getPosition() == 0 && m.isApproved());
        boolean answered = all.stream().anyMatch(m -> Message.OWNER.equals(m.getSenderType()) && m.isApproved());
        if (ProfileSettings.ANSWERED_ONLY.equals(settings.getVisibilityMode())) {
            conversation.setStatus(answered && initialApproved ? Conversation.PUBLISHED : Conversation.PENDING);
        } else if (initialApproved) {
            conversation.setStatus(Conversation.PUBLISHED);
        } else {
            conversation.setStatus(Conversation.PENDING);
        }
    }

    private Conversation lockConversation(UUID id) {
        Conversation conversation = conversations.findById(id)
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        if (conversation.isDeleted()) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        return conversation;
    }

    private Conversation ownedConversation(UUID userId, UUID id) {
        Profile profile = profileService.requireByUser(userId);
        Conversation conversation = lockConversation(id);
        if (!conversation.getProfileId().equals(profile.getId())) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        return conversation;
    }

    private ConversationView ownerView(Conversation conversation, Profile profile) {
        return toView(conversation, profile, messages.findByConversationIdOrderByPositionAsc(conversation.getId()),
                ViewerContext.ownerFor(profile.getUserId()));
    }

    private void ensureNotBlocked(Profile profile, AnonymousSession session) {
        if (blockedSenders.existsByProfileIdAndAnonymousSessionId(profile.getId(), session.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SENDER_BLOCKED", "Bu profile mesaj gönderemezsin.");
        }
    }

    private void enforceAnonymousRateLimit(HttpServletRequest request, String sessionId) {
        AppProperties.RateLimit limits = properties.rateLimit();
        rateLimiter.check("msg-ip", rateLimiter.clientKey(request), limits.messagesPerIpPerHour(), Duration.ofHours(1));
        if (sessionId != null) {
            rateLimiter.check("msg-session", sessionId, limits.messagesPerSessionPerHour(), Duration.ofHours(1));
        }
    }

    private boolean isOwner(Profile profile) {
        return currentUser.userId().map(profile.getUserId()::equals).orElse(false);
    }

    private ViewerContext context(Profile profile, HttpServletRequest request) {
        UUID sessionId = anonymousSessions.resolve(request).map(AnonymousSession::getId).orElse(null);
        return new ViewerContext(currentUser.userId().orElse(null), sessionId, false, currentUser.isAdmin());
    }

    private Page<ConversationView> page(List<Conversation> found, int size, Profile profile, ViewerContext context,
                                        boolean includePinnedInCursor) {
        boolean hasMore = found.size() > size;
        List<Conversation> items = hasMore ? found.subList(0, size) : found;
        Map<UUID, List<Message>> messageMap = messagesFor(items);
        List<ConversationView> views = items.stream()
                .map(c -> toView(c, profile, messageMap.getOrDefault(c.getId(), List.of()), context))
                .toList();
        String next = null;
        if (hasMore && !items.isEmpty()) {
            Conversation last = items.get(items.size() - 1);
            next = CursorCodec.encode(includePinnedInCursor && last.isPinned(), last.getLastActivityAt(), last.getId());
        }
        return new Page<>(views, next, hasMore);
    }

    private Map<UUID, List<Message>> messagesFor(Collection<Conversation> items) {
        if (items.isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = items.stream().map(Conversation::getId).toList();
        Map<UUID, List<Message>> map = new HashMap<>();
        for (Message message : messages.findByConversationIdInOrderByPositionAsc(ids)) {
            map.computeIfAbsent(message.getConversationId(), ignored -> new ArrayList<>()).add(message);
        }
        return map;
    }

    private ConversationView toView(Conversation conversation, Profile profile, List<Message> all, ViewerContext context) {
        boolean owner = context.isOwner(profile);
        boolean sender = context.isSender(conversation);
        boolean privileged = owner || sender || context.admin();

        List<MessageView> visible = new ArrayList<>();
        int pending = 0;
        for (Message message : all) {
            if (message.isPending()) {
                pending++;
            }
            if (Message.REJECTED.equals(message.getModerationStatus()) && !owner && !context.admin()) {
                if (!(sender && message.isAnonymous())) {
                    continue;
                }
            }
            if (!message.isApproved() && !privileged) {
                continue;
            }
            if (!message.isApproved() && sender && !owner && Message.OWNER.equals(message.getSenderType())) {
                continue;
            }
            String label = Message.OWNER.equals(message.getSenderType()) ? profile.getDisplayName() : "Anonim";
            visible.add(new MessageView(
                    message.getId(),
                    message.getSenderType(),
                    label,
                    message.getContent(),
                    message.getCreatedAt(),
                    privileged ? message.getModerationStatus() : Message.APPROVED,
                    (owner || context.admin()) && message.isFlagged()));
        }

        boolean blocked = (owner || context.admin()) && blockedSenders.existsByProfileIdAndAnonymousSessionId(
                conversation.getProfileId(), conversation.getAnonymousSessionId());

        ProfileSettings settings = profileService.settingsFor(profile);
        boolean canReply = false;
        if (!conversation.isClosed() && !conversation.isDeleted()) {
            if (owner) {
                canReply = true;
            } else if (sender && !conversation.isHidden() && settings.isAnonymousMessagesEnabled()
                    && !blockedSenders.existsByProfileIdAndAnonymousSessionId(profile.getId(), conversation.getAnonymousSessionId())) {
                boolean answered = all.stream().anyMatch(m -> Message.OWNER.equals(m.getSenderType()));
                Message lastActive = null;
                for (Message message : all) {
                    if (!Message.REJECTED.equals(message.getModerationStatus())) {
                        lastActive = message;
                    }
                }
                canReply = answered && lastActive != null && Message.OWNER.equals(lastActive.getSenderType());
            }
        }

        String role = owner ? "OWNER" : sender ? "ANONYMOUS_SENDER" : "VISITOR";
        Viewer viewer = new Viewer(role, canReply, (owner || sender) && !conversation.isClosed(), owner);

        return new ConversationView(
                conversation.getId(),
                new ProfileSummary(profile.getUsername(), profile.getDisplayName(), profile.getAvatarUrl(),
                        profileService.profileUrl(profile)),
                conversation.getCategory(),
                CATEGORIES.getOrDefault(conversation.getCategory(), "Diğer"),
                privileged || context.admin() ? conversation.getStatus() : (conversation.isPublished() ? Conversation.PUBLISHED : conversation.getStatus()),
                conversation.isPinned(),
                conversation.isClosed(),
                conversation.isOwnerReplied(),
                conversation.getCreatedAt(),
                conversation.getLastActivityAt(),
                visible,
                viewer,
                owner || context.admin() ? pending : (sender ? pending : 0),
                blocked,
                properties.baseUrl() + "/" + profile.getUsername() + "/c/" + conversation.getId(),
                conversation.isHidden());
    }

    private int clamp(int limit) {
        if (limit <= 0) {
            return 10;
        }
        return Math.min(limit, 30);
    }

    private record ViewerContext(UUID userId, UUID anonymousSessionId, boolean forceOwner, boolean admin) {
        static ViewerContext owner() {
            return new ViewerContext(null, null, true, false);
        }

        static ViewerContext ownerFor(UUID userId) {
            return new ViewerContext(userId, null, true, false);
        }

        static ViewerContext publicOnly(HttpServletRequest request) {
            return new ViewerContext(null, null, false, false);
        }

        boolean isOwner(Profile profile) {
            return forceOwner || (userId != null && userId.equals(profile.getUserId()));
        }

        boolean isSender(Conversation conversation) {
            return anonymousSessionId != null && anonymousSessionId.equals(conversation.getAnonymousSessionId());
        }
    }

    @SuppressWarnings("unused")
    private Set<UUID> unused() {
        return new HashSet<>();
    }
}
