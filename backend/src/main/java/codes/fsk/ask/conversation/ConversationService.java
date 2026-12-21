package codes.fsk.ask.conversation;

import codes.fsk.ask.profile.ProfileSettingsRepository;
import jakarta.persistence.LockModeType;
import jakarta.persistence.EntityNotFoundException;
import codes.fsk.ask.anonymous.AnonymousSession;
import codes.fsk.ask.anonymous.AnonymousSessionService;
import codes.fsk.ask.auth.CurrentUser;
import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.conversation.ConversationDtos.ConversationView;
import codes.fsk.ask.conversation.ConversationDtos.MessageView;
import codes.fsk.ask.conversation.ConversationDtos.ModerationRequest;
import codes.fsk.ask.conversation.ConversationDtos.Page;
import codes.fsk.ask.conversation.ConversationDtos.ProfileSummary;
import codes.fsk.ask.conversation.ConversationDtos.ReplyRequest;
import codes.fsk.ask.conversation.ConversationDtos.SubmissionResult;
import codes.fsk.ask.conversation.ConversationDtos.SubmitRequest;
import codes.fsk.ask.conversation.ConversationDtos.Viewer;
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
import jakarta.persistence.EntityManager;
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
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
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
    private final ProfileSettingsRepository settingsRepository;
    private final ProfileService profileService;
    private final AnonymousSessionService anonymousSessions;
    private final BlockedSenderRepository blockedSenders;
    private final NotificationRepository notifications;
    private final ContentModerationService moderation;
    private final RateLimiter rateLimiter;
    private final CaptchaService captcha;
    private final CurrentUser currentUser;
    private final AppProperties properties;
    private final EntityManager entityManager;
    private final DatabaseLocks locks;
    private final IdempotencyRepository idempotency;

    @Transactional
    public SubmissionResult submit(String username, SubmitRequest request, HttpServletRequest httpRequest,
                                   HttpServletResponse httpResponse) {
        return submit(username, request, null, httpRequest, httpResponse);
    }

    @Transactional
    public SubmissionResult submit(String username, SubmitRequest request, String idempotencyKeyHeader,
                                   HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        UUID idempotencyKey = requireIdempotencyKey(idempotencyKeyHeader);
        Profile profile = profileService.requirePublic(username);
        ProfileSettings settings = profileService.settingsFor(profile);
        if (!settings.isAnonymousMessagesEnabled()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "MESSAGES_DISABLED",
                    "Bu profil şu anda anonim mesaj kabul etmiyor.");
        }
        boolean acknowledgementMissing = request == null
                || request.acknowledgedPublic() == null
                || !request.acknowledgedPublic();
        if (acknowledgementMissing) {
            throw ApiException.badRequest("ACKNOWLEDGEMENT_REQUIRED",
                    "Göndermeden önce mesajının herkese açık görünebileceğini onaylamalısın.");
        }
        // Mesaj kategorileri kullanılmıyor. Veritabanı kısıtı için dahili bir değer saklanır.
        String category = "DIGER";
        String content = moderation.cleanMessage(request.content());
        if (isOwner(profile)) {
            throw ApiException.badRequest("OWN_PROFILE", "Kendi profiline anonim mesaj gönderemezsin.");
        }

        boolean acknowledgedPublic = Boolean.TRUE.equals(request.acknowledgedPublic());
        String requestHashInput = "ANONYMOUS_SUBMISSION\n" + profile.getId() + "\n"
                + acknowledgedPublic + "\n" + content;
        String requestHash = CryptoUtils.sha256(requestHashInput);
        AnonymousSession session = anonymousSessions.resolve(httpRequest)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "ANONYMOUS_SESSION_REQUIRED",
                        "Anonim oturumun başlatılamadı. Sayfayı yenileyip tekrar dene."));

        locks.lockIdempotencyKey(idempotencyKey);
        Optional<IdempotencyRecord> previous = idempotency.findById(idempotencyKey);
        if (previous.isPresent()) {
            IdempotencyRecord previousRecord = previous.get();
            return replaySubmission(previousRecord, profile, requestHash, session, settings);
        }

        String sessionKey = session.getId().toString();
        enforceAnonymousRateLimit(httpRequest, sessionKey);
        locks.lockSender(profile.getId(), session.getId());
        ensureNotBlocked(profile, session);

        boolean flagged = moderation.containsProfanity(content);
        boolean spam = moderation.looksLikeSpam(content);
        boolean rejectedForProfanity = flagged && moderation.rejectProfanity();
        if (rejectedForProfanity) {
            throw ApiException.badRequest("CONTENT_REJECTED", "Mesajın uygunsuz ifadeler içerdiği için gönderilemedi.");
        }
        Instant duplicateSince = duplicateWindowStart();
        long duplicateCount = messages.countRecentDuplicates(session.getId(), profile.getId(), content, duplicateSince);
        if (duplicateCount > 0) {
            throw ApiException.conflict("DUPLICATE_MESSAGE", "Aynı mesajı kısa süre önce gönderdin.");
        }

        String clientKey = rateLimiter.clientKey(httpRequest);
        int recent = rateLimiter.count("msg-ip", clientKey, Duration.ofHours(1));
        int suspiciousThreshold = properties.captcha().suspiciousThreshold();
        boolean suspicious = spam || recent >= suspiciousThreshold;
        String captchaToken = request.captchaToken();
        captcha.verifyIfRequired(captchaToken, suspicious);

        boolean autoApprove = settings.autoApprovesMessages() && !flagged && !spam;
        String moderationStatus = autoApprove ? Message.APPROVED : Message.PENDING;
        boolean moderationRequired = flagged || spam;
        Conversation newConversation = new Conversation(profile.getId(), session.getId(), category);
        Conversation conversation = conversations.save(newConversation);
        Message newMessage = new Message(conversation.getId(), Message.ANONYMOUS, content,
                moderationStatus, moderationRequired, 0);
        Message message = messages.save(newMessage);

        boolean publishImmediately = autoApprove && !ProfileSettings.ANSWERED_ONLY.equals(settings.getVisibilityMode());
        if (publishImmediately) {
            conversation.setStatus(Conversation.PUBLISHED);
        } else {
            conversation.setStatus(Conversation.PENDING);
        }
        conversations.save(conversation);
        Notification notification = new Notification(profile.getUserId(), "NEW_CONVERSATION", conversation.getId());
        notifications.save(notification);

        boolean pending = !message.isApproved() || !conversation.isPublished();
        String text = conversation.isPublished()
                ? "Mesajın gönderildi ve profilde yayınlandı."
                : "Mesajın gönderildi. Profil sahibi onayladığında yayınlanabilir.";
        IdempotencyRecord record = new IdempotencyRecord(
                idempotencyKey, IdempotencyRecord.ANONYMOUS_SUBMISSION, profile.getId(), requestHash,
                "ANONYMOUS", session.getId(), session.getId(),
                null,
                conversation.getId(), message.getId(), conversation.getStatus(), text, pending);
        idempotency.save(record);
        return new SubmissionResult(conversation.getId(), conversation.getStatus(), text, pending);
    }

    @Transactional(readOnly = true)
    public Page<ConversationView> publicFeed(String username, String filter, String cursor, int limit,
                                             HttpServletRequest request) {
        Profile profile = profileService.requirePublic(username);
        boolean filterMissing = filter == null || filter.isBlank();
        String selected = filterMissing ? "ALL" : filter.toUpperCase();
        if (!PUBLIC_FILTERS.contains(selected)) {
            throw ApiException.badRequest("INVALID_FILTER", "Geçersiz filtre.");
        }
        int size = clamp(limit);
        CursorCodec.Cursor decoded = CursorCodec.decode(cursor);
        boolean cursorPresent = decoded != null;
        boolean cursorPinned = cursorPresent && decoded.pinned();
        Instant cursorTime = cursorPresent ? decoded.time() : Instant.EPOCH;
        UUID cursorId = cursorPresent ? decoded.id() : new UUID(0, 0);
        PageRequest pageRequest = PageRequest.of(0, size + 1);
        List<Conversation> found = conversations.findPublicFeed(
                profile.getId(), selected, cursorPresent,
                cursorPinned,
                cursorTime,
                cursorId,
                pageRequest);
        ViewerContext viewer = ViewerContext.publicOnly(request);
        return page(found, size, profile, viewer, true);
    }

    @Transactional(readOnly = true)
    public Page<ConversationView> ownerFeed(UUID userId, String status, String cursor, int limit) {
        Profile profile = profileService.requireByUser(userId);
        boolean statusMissing = status == null || status.isBlank();
        String selected = statusMissing ? "ALL" : status.toUpperCase();
        if (!OWNER_FILTERS.contains(selected)) {
            throw ApiException.badRequest("INVALID_FILTER", "Geçersiz filtre.");
        }
        int size = clamp(limit);
        CursorCodec.Cursor decoded = CursorCodec.decode(cursor);
        boolean cursorPresent = decoded != null;
        boolean cursorPinned = cursorPresent && decoded.pinned();
        Instant cursorTime = cursorPresent ? decoded.time() : Instant.EPOCH;
        UUID cursorId = cursorPresent ? decoded.id() : new UUID(0, 0);
        PageRequest pageRequest = PageRequest.of(0, size + 1);
        List<Conversation> found = conversations.findOwnerFeed(
                profile.getId(), selected, cursorPresent,
                cursorPinned,
                cursorTime,
                cursorId,
                pageRequest);
        ViewerContext viewer = ViewerContext.owner();
        return page(found, size, profile, viewer, true);
    }

    @Transactional(readOnly = true)
    public Page<ConversationView> anonymousInbox(String cursor, int limit, HttpServletRequest request) {
        Optional<AnonymousSession> session = anonymousSessions.resolve(request);
        if (session.isEmpty()) {
            return new Page<>(List.of(), null, false);
        }
        UUID sessionId = session.get().getId();
        int size = clamp(limit);
        CursorCodec.Cursor decoded = CursorCodec.decode(cursor);
        boolean cursorPresent = decoded != null;
        Instant cursorTime = cursorPresent ? decoded.time() : Instant.EPOCH;
        UUID cursorId = cursorPresent ? decoded.id() : new UUID(0, 0);
        PageRequest pageRequest = PageRequest.of(0, size + 1);
        List<Conversation> found = conversations.findAnonymousInbox(
                sessionId, cursorPresent,
                cursorTime,
                cursorId,
                pageRequest);
        boolean hasMore = found.size() > size;
        List<Conversation> items = hasMore ? found.subList(0, size) : found;
        Set<UUID> profileIds = items.stream().map(Conversation::getProfileId).collect(Collectors.toSet());
        Map<UUID, Profile> profileMap = profiles.findAllById(profileIds)
                .stream().collect(Collectors.toMap(Profile::getId, p -> p));
        Map<UUID, List<Message>> messageMap = messagesFor(items);
        UUID userId = currentUser.userId().orElse(null);
        boolean admin = currentUser.isAdmin();
        ViewerContext context = new ViewerContext(userId, sessionId, false, admin);
        Set<UUID> blockedProfiles = Set.of();
        Map<UUID, ProfileSettings> settingsMap = Map.of();
        if (!items.isEmpty()) {
            List<UUID> blockedProfileIds = blockedSenders.findBlockedProfileIds(sessionId, profileMap.keySet());
            blockedProfiles = new HashSet<>(blockedProfileIds);
            settingsMap = settingsRepository.findAllById(profileMap.keySet()).stream()
                    .collect(Collectors.toMap(ProfileSettings::getProfileId, settings -> settings));
        }
        List<ConversationView> views = new ArrayList<>();
        for (Conversation conversation : items) {
            Profile profile = profileMap.get(conversation.getProfileId());
            if (profile == null) {
                continue;
            }
            boolean profileBlocked = blockedProfiles.contains(conversation.getProfileId());
            boolean sameSession = sessionId.equals(conversation.getAnonymousSessionId());
            boolean blocked = profileBlocked && sameSession;
            ProfileSettings defaultSettings = new ProfileSettings(profile.getId());
            ProfileSettings settings = settingsMap.getOrDefault(profile.getId(), defaultSettings);
            List<Message> conversationMessages = messageMap.getOrDefault(conversation.getId(), List.of());
            views.add(toView(conversation, profile, conversationMessages, context, blocked, settings));
        }
        String next = null;
        boolean nextPageAvailable = hasMore && !items.isEmpty();
        if (nextPageAvailable) {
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
        boolean hiddenFromViewer = !conversation.isPublished() && !participant && !context.admin();
        if (hiddenFromViewer) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        List<Message> conversationMessages = messages.findByConversationIdOrderByPositionAsc(id);
        return toView(conversation, profile, conversationMessages, context);
    }

    @Transactional
    public ConversationView reply(UUID id, ReplyRequest request, HttpServletRequest httpRequest,
                                  HttpServletResponse httpResponse) {
        return reply(id, request, null, httpRequest, httpResponse);
    }

    @Transactional
    public ConversationView reply(UUID id, ReplyRequest request, String idempotencyKeyHeader,
                                  HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        UUID idempotencyKey = requireIdempotencyKey(idempotencyKeyHeader);
        String requestedContent = request == null ? null : request.content();
        String content = moderation.cleanMessage(requestedContent);
        verifyReplyCaptchaBeforeLock(id, request, content, httpRequest);

        Conversation snapshot = conversations.findById(id)
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        String requestHashInput = "REPLY\n" + id + "\n" + content;
        String requestHash = CryptoUtils.sha256(requestHashInput);
        locks.lockIdempotencyKey(idempotencyKey);
        Optional<IdempotencyRecord> previous = idempotency.findById(idempotencyKey);
        if (previous.isPresent()) {
            IdempotencyRecord previousRecord = previous.get();
            return replayReply(previousRecord, id, requestHash, httpRequest);
        }

        Profile snapshotProfile = profiles.findById(snapshot.getProfileId())
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        ViewerContext snapshotContext = context(snapshotProfile, httpRequest);
        boolean anonymousSenderReply = !snapshotContext.isOwner(snapshotProfile) && snapshotContext.isSender(snapshot);
        if (anonymousSenderReply) {
            locks.lockSender(snapshot.getProfileId(), snapshot.getAnonymousSessionId());
        }

        Conversation conversation = lockConversation(id);
        Profile profile = profiles.findById(conversation.getProfileId())
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        ViewerContext context = context(profile, httpRequest);
        boolean owner = context.isOwner(profile);
        boolean sender = context.isSender(conversation);

        boolean outsider = !owner && !sender;
        if (outsider) {
            throw ApiException.forbidden("Bu konuşmaya yalnızca profil sahibi ve mesajı gönderen anonim kişi yanıt verebilir.");
        }
        if (conversation.isClosed()) {
            throw ApiException.conflict("CONVERSATION_CLOSED", "Bu konuşma sonlandırıldı. Yeni yanıt gönderilemez.");
        }

        List<Message> existing = messages.findByConversationIdOrderByPositionAsc(id);
        int position;
        if (existing.isEmpty()) {
            position = 0;
        } else {
            Message lastExisting = existing.get(existing.size() - 1);
            position = lastExisting.getPosition() + 1;
        }

        Message savedMessage;
        if (owner) {
            String ownerKey = profile.getUserId().toString();
            rateLimiter.check("owner-reply", ownerKey, 120, Duration.ofHours(1));
            boolean hasPendingAnonymousMessage = existing.stream().anyMatch(m -> m.isAnonymous() && m.isPending());
            if (hasPendingAnonymousMessage) {
                existing.stream().filter(m -> m.isAnonymous() && m.isPending()).forEach(Message::approve);
                messages.saveAll(existing);
            }
            Message ownerMessage = new Message(id, Message.OWNER, content, Message.APPROVED, false, position);
            savedMessage = messages.save(ownerMessage);
            conversation.markOwnerReplied();
            if (!conversation.isHidden()) {
                conversation.setStatus(Conversation.PUBLISHED);
            }
        } else {
            if (conversation.isHidden()) {
                throw ApiException.conflict("CONVERSATION_HIDDEN", "Gizlenmiş konuşmaya yanıt verilemez.");
            }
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
            boolean waitingForOwner = Message.ANONYMOUS.equals(last.getSenderType())
                    && !Message.REJECTED.equals(last.getModerationStatus());
            if (waitingForOwner) {
                throw ApiException.conflict("AWAITING_OWNER", "Profil sahibinin yanıtını beklemelisin.");
            }
            String sessionKey = session.getId().toString();
            enforceAnonymousRateLimit(httpRequest, sessionKey);
            boolean flagged = moderation.containsProfanity(content);
            boolean spam = moderation.looksLikeSpam(content);
            boolean rejectedForProfanity = flagged && moderation.rejectProfanity();
            if (rejectedForProfanity) {
                throw ApiException.badRequest("CONTENT_REJECTED", "Mesajın uygunsuz ifadeler içerdiği için gönderilemedi.");
            }
            Instant duplicateSince = duplicateWindowStart();
            long duplicateCount = messages.countRecentDuplicates(session.getId(), profile.getId(), content, duplicateSince);
            if (duplicateCount > 0) {
                throw ApiException.conflict("DUPLICATE_MESSAGE", "Aynı mesajı kısa süre önce gönderdin.");
            }

            boolean autoApprove = settings.autoApprovesMessages() && !flagged && !spam;
            String moderationStatus = autoApprove ? Message.APPROVED : Message.PENDING;
            boolean moderationRequired = flagged || spam;
            Message anonymousMessage = new Message(id, Message.ANONYMOUS, content, moderationStatus,
                    moderationRequired, position);
            savedMessage = messages.save(anonymousMessage);
            Notification notification = new Notification(profile.getUserId(), "ANONYMOUS_REPLY", id);
            notifications.save(notification);
            anonymousSessions.refreshCookieIfPresent(httpRequest, httpResponse);
        }
        conversation.touchActivity();
        conversations.save(conversation);
        UUID actorId = owner ? profile.getUserId() : conversation.getAnonymousSessionId();
        String operation = owner ? IdempotencyRecord.OWNER_REPLY : IdempotencyRecord.ANONYMOUS_REPLY;
        String actorType = owner ? "USER" : "ANONYMOUS";
        UUID anonymousSessionId = owner ? null : conversation.getAnonymousSessionId();
        IdempotencyRecord record = new IdempotencyRecord(
                idempotencyKey,
                operation,
                id,
                requestHash,
                actorType,
                actorId,
                anonymousSessionId,
                null,
                id,
                savedMessage.getId(),
                conversation.getStatus(),
                null,
                null);
        idempotency.save(record);
        List<Message> conversationMessages = messages.findByConversationIdOrderByPositionAsc(id);
        ViewerContext updatedContext = context(profile, httpRequest);
        return toView(conversation, profile, conversationMessages, updatedContext);
    }

    /**
     * Performs the external CAPTCHA check before the conversation row is locked.
     * Business rules are checked again under the lock before any write.
     */
    private void verifyReplyCaptchaBeforeLock(UUID id, ReplyRequest request, String content, HttpServletRequest httpRequest) {
        boolean captchaDisabled = !captcha.required(true) && !captcha.required(false);
        if (captchaDisabled) {
            return;
        }
        Conversation conversation = conversations.findById(id).orElse(null);
        boolean conversationUnavailable = conversation == null || conversation.isDeleted();
        if (conversationUnavailable) {
            return;
        }
        Profile profile = profiles.findById(conversation.getProfileId()).orElse(null);
        if (profile == null) {
            return;
        }
        ViewerContext context = context(profile, httpRequest);
        boolean captchaNotApplicable = context.isOwner(profile)
                || !context.isSender(conversation)
                || conversation.isClosed()
                || conversation.isHidden();
        if (captchaNotApplicable) {
            return;
        }
        ProfileSettings settings = profileService.settingsFor(profile);
        if (!settings.isAnonymousMessagesEnabled()) {
            return;
        }
        Optional<AnonymousSession> session = anonymousSessions.resolve(httpRequest);
        if (session.isEmpty()) {
            return;
        }
        UUID sessionId = session.get().getId();
        boolean senderBlocked = blockedSenders.existsByProfileIdAndAnonymousSessionId(profile.getId(), sessionId);
        if (senderBlocked) {
            return;
        }
        List<Message> existing = messages.findByConversationIdOrderByPositionAsc(id);
        boolean ownerHasAnswered = existing.stream().anyMatch(m -> Message.OWNER.equals(m.getSenderType()));
        boolean ownerReplyMissing = !ownerHasAnswered || existing.isEmpty();
        if (ownerReplyMissing) {
            return;
        }
        Message last = existing.get(existing.size() - 1);
        boolean waitingForOwner = Message.ANONYMOUS.equals(last.getSenderType())
                && !Message.REJECTED.equals(last.getModerationStatus());
        if (waitingForOwner) {
            return;
        }
        AppProperties.RateLimit limits = properties.rateLimit();
        boolean rateLimitReached = false;
        if (limits.enabled()) {
            String clientKey = rateLimiter.clientKey(httpRequest);
            int requestsFromIp = rateLimiter.count("msg-ip", clientKey, Duration.ofHours(1));
            boolean ipLimitReached = requestsFromIp >= limits.messagesPerIpPerHour();
            if (ipLimitReached) {
                rateLimitReached = true;
            } else {
                int requestsFromSession = rateLimiter.count("msg-session", sessionId.toString(), Duration.ofHours(1));
                rateLimitReached = requestsFromSession >= limits.messagesPerSessionPerHour();
            }
        }
        if (rateLimitReached) {
            return;
        }
        boolean flagged = moderation.containsProfanity(content);
        boolean spam = moderation.looksLikeSpam(content);
        boolean rejectedForProfanity = flagged && moderation.rejectProfanity();
        if (rejectedForProfanity) {
            return;
        }
        Instant duplicateSince = duplicateWindowStart();
        long duplicateCount = messages.countRecentDuplicates(sessionId, profile.getId(), content, duplicateSince);
        if (duplicateCount > 0) {
            return;
        }
        String clientKey = rateLimiter.clientKey(httpRequest);
        int recent = rateLimiter.count("msg-ip", clientKey, Duration.ofHours(1));
        String captchaToken = request == null ? null : request.captchaToken();
        int suspiciousThreshold = properties.captcha().suspiciousThreshold();
        boolean suspicious = spam || recent >= suspiciousThreshold;
        captcha.verifyIfRequired(captchaToken, suspicious);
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
        List<Message> conversationMessages = messages.findByConversationIdOrderByPositionAsc(id);
        return toView(conversation, profile, conversationMessages, context);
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
            boolean publishAllowed = !ProfileSettings.ANSWERED_ONLY.equals(settings.getVisibilityMode()) || answered;
            if (publishAllowed) {
                conversation.setStatus(Conversation.PUBLISHED);
            }
        }
        conversations.save(conversation);
        return ownerView(conversation, profile);
    }

    @Transactional
    public ConversationView approveMessage(UUID userId, UUID messageId) {
        return approveMessage(userId, messageId, (Long) null);
    }

    @Transactional
    public ConversationView approveMessage(UUID userId, UUID messageId, ModerationRequest request) {
        boolean requestMissing = request == null;
        Long expectedModerationRevision = requestMissing ? null : request.expectedModerationRevision();
        return approveMessage(userId, messageId, expectedModerationRevision);
    }

    @Transactional
    public ConversationView approveMessage(UUID userId, UUID messageId, Long expectedModerationRevision) {
        UUID conversationId = messages.findConversationIdById(messageId)
                .orElseThrow(() -> ApiException.notFound("Mesaj bulunamadı."));
        Conversation conversation = ownedConversation(userId, conversationId);
        Message message = lockMessage(messageId);
        requireExpectedRevision(message, expectedModerationRevision);
        if (Message.APPROVED.equals(message.getModerationStatus())) {
            Profile profile = profileService.requireByUser(userId);
            return ownerView(conversation, profile);
        }
        // Pending messages and previously rejected messages may be approved.
        // The rejected-message approval is exposed by the owner interface as "Yine de onayla".
        message.approve();
        messages.save(message);
        Profile profile = profileService.requireByUser(userId);
        refreshPublication(conversation, profile);
        conversations.save(conversation);
        return ownerView(conversation, profile);
    }

    @Transactional
    public ConversationView rejectMessage(UUID userId, UUID messageId) {
        return rejectMessage(userId, messageId, (Long) null);
    }

    @Transactional
    public ConversationView rejectMessage(UUID userId, UUID messageId, ModerationRequest request) {
        boolean requestMissing = request == null;
        Long expectedModerationRevision = requestMissing ? null : request.expectedModerationRevision();
        return rejectMessage(userId, messageId, expectedModerationRevision);
    }

    @Transactional
    public ConversationView rejectMessage(UUID userId, UUID messageId, Long expectedModerationRevision) {
        UUID conversationId = messages.findConversationIdById(messageId)
                .orElseThrow(() -> ApiException.notFound("Mesaj bulunamadı."));
        Conversation conversation = ownedConversation(userId, conversationId);
        Message message = lockMessage(messageId);
        requireExpectedRevision(message, expectedModerationRevision);
        if (Message.OWNER.equals(message.getSenderType())) {
            throw ApiException.badRequest("INVALID_ACTION", "Kendi yanıtını reddedemezsin.");
        }
        if (Message.REJECTED.equals(message.getModerationStatus())) {
            Profile profile = profileService.requireByUser(userId);
            return ownerView(conversation, profile);
        }
        if (!message.isPending()) {
            throw ApiException.conflict("MESSAGE_ALREADY_MODERATED",
                    "Bu mesaj daha önce sonuçlandırıldı. Reddetme işlemi uygulanmadı.");
        }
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
        Profile profile = profileService.requireByUser(userId);
        return ownerView(conversation, profile);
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
        boolean pinUnpublished = pinned && !conversation.isPublished();
        if (pinUnpublished) {
            throw ApiException.badRequest("NOT_PUBLISHED", "Yalnızca yayınlanmış konuşmalar sabitlenebilir.");
        }
        conversation.setPinned(pinned);
        conversations.save(conversation);
        Profile profile = profileService.requireByUser(userId);
        return ownerView(conversation, profile);
    }

    @Transactional
    public ConversationView blockSender(UUID userId, UUID id) {
        lockSenderForConversation(userId, id);
        Conversation conversation = ownedConversation(userId, id);
        UUID blockedSenderId = UUID.randomUUID();
        Instant now = Instant.now();
        blockedSenders.insertIfAbsent(blockedSenderId, conversation.getProfileId(),
                conversation.getAnonymousSessionId(), conversation.getId(), now);
        Profile profile = profileService.requireByUser(userId);
        return ownerView(conversation, profile);
    }

    @Transactional
    public ConversationView unblockSender(UUID userId, UUID id) {
        lockSenderForConversation(userId, id);
        Conversation conversation = ownedConversation(userId, id);
        // ownedConversation locks the conversation row so block and unblock on this conversation are ordered.
        UUID profileId = conversation.getProfileId();
        UUID anonymousSessionId = conversation.getAnonymousSessionId();
        blockedSenders.findByProfileIdAndAnonymousSessionId(profileId, anonymousSessionId)
                .ifPresent(blockedSenders::delete);
        Profile profile = profileService.requireByUser(userId);
        return ownerView(conversation, profile);
    }

    @Transactional
    public void unblockSenderById(UUID userId, UUID blockedSenderId) {
        Profile profile = profileService.requireByUser(userId);
        UUID profileId = profile.getId();
        blockedSenders.findByIdAndProfileId(blockedSenderId, profileId).ifPresent(blocked -> {
            locks.lockSender(blocked.getProfileId(), blocked.getAnonymousSessionId());
            blockedSenders.findByIdAndProfileId(blockedSenderId, profileId).ifPresent(blockedSenders::delete);
        });
    }

    @Transactional
    public void adminHide(UUID id) {
        Conversation conversation = conversations.findByIdForUpdate(id)
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        if (!conversation.isDeleted()) {
            conversation.setStatus(Conversation.HIDDEN);
            conversations.save(conversation);
        }
    }

    @Transactional(readOnly = true)
    public ConversationView adminView(UUID id) {
        Conversation conversation = conversations.findById(id).orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        Profile profile = profiles.findById(conversation.getProfileId()).orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        List<Message> conversationMessages = messages.findByConversationIdOrderByPositionAsc(id);
        ViewerContext adminContext = new ViewerContext(null, null, false, true);
        return toView(conversation, profile, conversationMessages, adminContext);
    }

    public boolean isPubliclyVisible(Conversation conversation) {
        return conversation.isPublished();
    }

    private void refreshPublication(Conversation conversation, Profile profile) {
        boolean publicationLocked = conversation.isHidden() || conversation.isDeleted();
        if (publicationLocked) {
            return;
        }
        ProfileSettings settings = profileService.settingsFor(profile);
        List<Message> all = messages.findByConversationIdOrderByPositionAsc(conversation.getId());
        boolean initialApproved = all.stream().anyMatch(m -> m.getPosition() == 0 && m.isApproved());
        boolean answered = all.stream().anyMatch(m -> Message.OWNER.equals(m.getSenderType()) && m.isApproved());
        if (ProfileSettings.ANSWERED_ONLY.equals(settings.getVisibilityMode())) {
            boolean publishAnsweredConversation = answered && initialApproved;
            conversation.setStatus(publishAnsweredConversation ? Conversation.PUBLISHED : Conversation.PENDING);
        } else if (initialApproved) {
            conversation.setStatus(Conversation.PUBLISHED);
        } else {
            conversation.setStatus(Conversation.PENDING);
        }
    }

    private UUID requireIdempotencyKey(String value) {
        boolean keyMissing = value == null || value.isBlank();
        if (keyMissing) {
            throw ApiException.badRequest("INVALID_IDEMPOTENCY_KEY", "İstek anahtarı geçerli bir UUID olmalıdır.");
        }
        String candidate = value.trim();
        if (!candidate.matches("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")) {
            throw ApiException.badRequest("INVALID_IDEMPOTENCY_KEY", "İstek anahtarı geçerli bir UUID olmalıdır.");
        }
        return UUID.fromString(candidate);
    }

    private void requireSameRequest(IdempotencyRecord record, String operation, UUID scopeId, String requestHash) {
        boolean differentRequest = !record.getOperation().equals(operation)
                || !record.getScopeId().equals(scopeId)
                || !record.getRequestHash().equals(requestHash);
        if (differentRequest) {
            throw ApiException.conflict("IDEMPOTENCY_KEY_REUSED",
                    "Bu istek anahtarı farklı bir gönderim için kullanılmış.");
        }
    }

    private SubmissionResult replaySubmission(IdempotencyRecord record, Profile profile, String requestHash,
                                              AnonymousSession session, ProfileSettings settings) {
        requireSameRequest(record, IdempotencyRecord.ANONYMOUS_SUBMISSION, profile.getId(), requestHash);
        if (isOwner(profile)) {
            throw ApiException.badRequest("OWN_PROFILE", "Kendi profiline anonim mesaj gönderemezsin.");
        }
        boolean differentSession = !session.getId().equals(record.getAnonymousSessionId());
        if (differentSession) {
            throw ApiException.conflict("IDEMPOTENCY_KEY_REUSED",
                    "Bu istek anahtarı başka bir anonim oturuma ait.");
        }
        locks.lockSender(profile.getId(), session.getId());
        if (!settings.isAnonymousMessagesEnabled()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "MESSAGES_DISABLED",
                    "Bu profil şu anda anonim mesaj kabul etmiyor.");
        }
        ensureNotBlocked(profile, session);
        Conversation conversation = conversations.findByIdForUpdate(record.getConversationId())
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        boolean conversationUnavailable = conversation.isDeleted()
                || !conversation.getProfileId().equals(profile.getId())
                || !conversation.getAnonymousSessionId().equals(session.getId());
        if (conversationUnavailable) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        boolean responsePending = Boolean.TRUE.equals(record.getResponsePending());
        return new SubmissionResult(conversation.getId(), record.getResponseStatus(), record.getResponseMessage(),
                responsePending);
    }

    private ConversationView replayReply(IdempotencyRecord record, UUID conversationId, String requestHash,
                                         HttpServletRequest request) {
        boolean replyOperation = IdempotencyRecord.ANONYMOUS_REPLY.equals(record.getOperation())
                || IdempotencyRecord.OWNER_REPLY.equals(record.getOperation());
        boolean differentRequest = !record.getScopeId().equals(conversationId)
                || !record.getRequestHash().equals(requestHash)
                || !replyOperation;
        if (differentRequest) {
            throw ApiException.conflict("IDEMPOTENCY_KEY_REUSED",
                    "Bu istek anahtarı farklı bir gönderim için kullanılmış.");
        }
        Conversation snapshot = conversations.findById(conversationId)
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        Profile profile = profiles.findById(snapshot.getProfileId())
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        ViewerContext context = context(profile, request);

        if (IdempotencyRecord.OWNER_REPLY.equals(record.getOperation())) {
            boolean unauthorizedOwner = !context.isOwner(profile) || !profile.getUserId().equals(record.getActorId());
            if (unauthorizedOwner) {
                throw ApiException.forbidden("Bu konuşmaya yalnızca profil sahibi ve mesajı gönderen anonim kişi yanıt verebilir.");
            }
        } else {
            AnonymousSession session = anonymousSessions.resolve(request)
                    .orElseThrow(() -> ApiException.forbidden("Anonim oturumun bulunamadı."));
            boolean differentSession = !session.getId().equals(record.getAnonymousSessionId());
            if (differentSession) {
                throw ApiException.conflict("IDEMPOTENCY_KEY_REUSED",
                        "Bu istek anahtarı başka bir anonim oturuma ait.");
            }
            boolean differentConversationSender = !snapshot.getAnonymousSessionId().equals(session.getId());
            if (differentConversationSender) {
                throw ApiException.forbidden("Bu konuşmaya yalnızca profil sahibi ve mesajı gönderen anonim kişi yanıt verebilir.");
            }
            locks.lockSender(profile.getId(), session.getId());
            ProfileSettings settings = profileService.settingsFor(profile);
            if (!settings.isAnonymousMessagesEnabled()) {
                throw new ApiException(HttpStatus.FORBIDDEN, "MESSAGES_DISABLED",
                        "Bu profil şu anda anonim mesaj kabul etmiyor.");
            }
            ensureNotBlocked(profile, session);
        }

        Conversation conversation = conversations.findByIdForUpdate(conversationId)
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        if (conversation.isDeleted()) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        boolean hiddenAnonymousReply = IdempotencyRecord.ANONYMOUS_REPLY.equals(record.getOperation())
                && conversation.isHidden();
        if (hiddenAnonymousReply) {
            throw ApiException.conflict("CONVERSATION_HIDDEN", "Gizlenmiş konuşmaya yanıt verilemez.");
        }
        Profile currentProfile = profiles.findById(conversation.getProfileId())
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        ViewerContext currentContext = context(currentProfile, request);
        boolean ownerNoLongerAuthorized = !currentContext.isOwner(currentProfile)
                || !currentProfile.getUserId().equals(record.getActorId());
        boolean unauthorizedOwnerReplay = IdempotencyRecord.OWNER_REPLY.equals(record.getOperation())
                && ownerNoLongerAuthorized;
        if (unauthorizedOwnerReplay) {
            throw ApiException.forbidden("Bu konuşmaya yalnızca profil sahibi ve mesajı gönderen anonim kişi yanıt verebilir.");
        }
        boolean unauthorizedAnonymousReplay = IdempotencyRecord.ANONYMOUS_REPLY.equals(record.getOperation())
                && !currentContext.isSender(conversation);
        if (unauthorizedAnonymousReplay) {
            throw ApiException.forbidden("Bu konuşmaya yalnızca profil sahibi ve mesajı gönderen anonim kişi yanıt verebilir.");
        }
        List<Message> conversationMessages = messages.findByConversationIdOrderByPositionAsc(conversationId);
        return toView(conversation, currentProfile, conversationMessages, currentContext);
    }

    private Conversation lockConversation(UUID id) {
        Conversation conversation = conversations.findByIdForUpdate(id)
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        if (conversation.isDeleted()) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        return conversation;
    }

    private Message lockMessage(UUID messageId) {
        Message message = messages.findByIdForUpdate(messageId)
                .orElseThrow(() -> ApiException.notFound("Mesaj bulunamadı."));
        try {
            entityManager.refresh(message, LockModeType.PESSIMISTIC_WRITE);
        } catch (EntityNotFoundException ex) {
            throw ApiException.notFound("Mesaj bulunamadı.");
        }
        return message;
    }

    private void requireExpectedRevision(Message message, Long expectedModerationRevision) {
        if (expectedModerationRevision == null) {
            throw ApiException.badRequest("MODERATION_REVISION_REQUIRED",
                    "Moderasyon işlemi için mesajın güncel revizyonu gereklidir.");
        }
        if (expectedModerationRevision < 0) {
            throw ApiException.badRequest("INVALID_MODERATION_REVISION",
                    "Moderasyon revizyonu geçersiz.");
        }
        if (expectedModerationRevision != message.getModerationRevision()) {
            throw ApiException.conflict("MODERATION_STATE_CHANGED",
                    "Bu mesajın moderasyon durumu değişti. Güncel durumu görmek için sayfa yenilendi.");
        }
    }

    private void lockSenderForConversation(UUID userId, UUID id) {
        Profile profile = profileService.requireByUser(userId);
        Conversation conversation = conversations.findById(id)
                .orElseThrow(() -> ApiException.notFound("Konuşma bulunamadı."));
        boolean differentProfile = !conversation.getProfileId().equals(profile.getId());
        if (differentProfile) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        locks.lockSender(conversation.getProfileId(), conversation.getAnonymousSessionId());
    }

    private Conversation ownedConversation(UUID userId, UUID id) {
        Profile profile = profileService.requireByUser(userId);
        Conversation conversation = lockConversation(id);
        boolean differentProfile = !conversation.getProfileId().equals(profile.getId());
        if (differentProfile) {
            throw ApiException.notFound("Konuşma bulunamadı.");
        }
        return conversation;
    }

    private ConversationView ownerView(Conversation conversation, Profile profile) {
        List<Message> conversationMessages = messages.findByConversationIdOrderByPositionAsc(conversation.getId());
        ViewerContext ownerContext = ViewerContext.ownerFor(profile.getUserId());
        return toView(conversation, profile, conversationMessages, ownerContext);
    }

    private void ensureNotBlocked(Profile profile, AnonymousSession session) {
        boolean senderBlocked = blockedSenders.existsByProfileIdAndAnonymousSessionId(profile.getId(), session.getId());
        if (senderBlocked) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SENDER_BLOCKED", "Bu profile mesaj gönderemezsin.");
        }
    }

    private void enforceAnonymousRateLimit(HttpServletRequest request, String sessionId) {
        AppProperties.RateLimit limits = properties.rateLimit();
        String clientKey = rateLimiter.clientKey(request);
        Duration oneHour = Duration.ofHours(1);
        int messagesPerIpPerHour = limits.messagesPerIpPerHour();
        rateLimiter.check("msg-ip", clientKey, messagesPerIpPerHour, oneHour);
        if (sessionId != null) {
            int messagesPerSessionPerHour = limits.messagesPerSessionPerHour();
            rateLimiter.check("msg-session", sessionId, messagesPerSessionPerHour, oneHour);
        }
    }

    private boolean isOwner(Profile profile) {
        Optional<UUID> userId = currentUser.userId();
        return userId.map(profile.getUserId()::equals).orElse(false);
    }

    private Instant duplicateWindowStart() {
        int windowMinutes = Math.max(1, properties.moderation().spamDuplicateWindowMinutes());
        return Instant.now().minus(Duration.ofMinutes(windowMinutes));
    }

    private ViewerContext context(Profile profile, HttpServletRequest request) {
        Optional<AnonymousSession> session = anonymousSessions.resolve(request);
        UUID sessionId = session.map(AnonymousSession::getId).orElse(null);
        UUID userId = currentUser.userId().orElse(null);
        boolean admin = currentUser.isAdmin();
        return new ViewerContext(userId, sessionId, false, admin);
    }

    private Page<ConversationView> page(List<Conversation> found, int size, Profile profile, ViewerContext context,
                                        boolean includePinnedInCursor) {
        boolean hasMore = found.size() > size;
        List<Conversation> items = hasMore ? found.subList(0, size) : found;
        Map<UUID, List<Message>> messageMap = messagesFor(items);
        Set<UUID> blockedSessions = Set.of();
        boolean canSeeBlockedSenders = context.forceOwner() || context.isOwner(profile) || context.admin();
        boolean loadBlockedSenders = !items.isEmpty() && canSeeBlockedSenders;
        if (loadBlockedSenders) {
            Set<UUID> sessionIds = items.stream().map(Conversation::getAnonymousSessionId).collect(Collectors.toSet());
            List<UUID> blockedSessionIds = blockedSenders.findBlockedSessionIds(profile.getId(), sessionIds);
            blockedSessions = new HashSet<>(blockedSessionIds);
        }
        Set<UUID> blocked = blockedSessions;
        List<ConversationView> views = items.stream()
                .map(c -> {
                    List<Message> conversationMessages = messageMap.getOrDefault(c.getId(), List.of());
                    boolean senderBlocked = blocked.contains(c.getAnonymousSessionId());
                    return toView(c, profile, conversationMessages, context, senderBlocked);
                })
                .toList();
        String next = null;
        boolean nextPageAvailable = hasMore && !items.isEmpty();
        if (nextPageAvailable) {
            Conversation last = items.get(items.size() - 1);
            boolean cursorPinned = includePinnedInCursor && last.isPinned();
            next = CursorCodec.encode(cursorPinned, last.getLastActivityAt(), last.getId());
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
        boolean blocked = false;
        boolean canSeeBlockedSender = context.isOwner(profile) || context.admin() || context.isSender(conversation);
        if (canSeeBlockedSender) {
            blocked = blockedSenders.existsByProfileIdAndAnonymousSessionId(
                    conversation.getProfileId(), conversation.getAnonymousSessionId());
        }
        ProfileSettings settings = profileService.settingsFor(profile);
        return toView(conversation, profile, all, context, blocked, settings);
    }

    private ConversationView toView(Conversation conversation, Profile profile, List<Message> all, ViewerContext context,
                                    boolean senderBlocked) {
        ProfileSettings settings = profileService.settingsFor(profile);
        return toView(conversation, profile, all, context, senderBlocked, settings);
    }

    private ConversationView toView(Conversation conversation, Profile profile, List<Message> all, ViewerContext context,
                                    boolean senderBlocked, ProfileSettings settings) {
        boolean owner = context.isOwner(profile);
        boolean sender = context.isSender(conversation);
        boolean privileged = owner || sender || context.admin();

        List<MessageView> visible = new ArrayList<>();
        int pending = 0;
        for (Message message : all) {
            if (message.isPending()) {
                pending++;
            }
            boolean rejectedHiddenFromOthers = Message.REJECTED.equals(message.getModerationStatus())
                    && !owner
                    && !context.admin();
            if (rejectedHiddenFromOthers) {
                boolean senderOwnAnonymousMessage = sender && message.isAnonymous();
                if (!senderOwnAnonymousMessage) {
                    continue;
                }
            }
            boolean unapprovedHiddenFromVisitor = !message.isApproved() && !privileged;
            if (unapprovedHiddenFromVisitor) {
                continue;
            }
            boolean unapprovedOwnerMessageHiddenFromSender = !message.isApproved()
                    && sender
                    && !owner
                    && Message.OWNER.equals(message.getSenderType());
            if (unapprovedOwnerMessageHiddenFromSender) {
                continue;
            }
            boolean ownerMessage = Message.OWNER.equals(message.getSenderType());
            String label = ownerMessage ? profile.getDisplayName() : "Anonim";
            String moderationStatus = privileged ? message.getModerationStatus() : Message.APPROVED;
            boolean ownerOrAdmin = owner || context.admin();
            boolean flagged = ownerOrAdmin && message.isFlagged();
            Long moderationRevision = ownerOrAdmin ? message.getModerationRevision() : null;
            visible.add(new MessageView(
                    message.getId(),
                    message.getSenderType(),
                    label,
                    message.getContent(),
                    message.getCreatedAt(),
                    moderationStatus,
                    flagged,
                    moderationRevision));
        }

        boolean ownerOrAdmin = owner || context.admin();
        boolean blocked = ownerOrAdmin && senderBlocked;

        boolean canReply = false;
        boolean conversationOpen = !conversation.isClosed() && !conversation.isDeleted();
        if (conversationOpen) {
            if (owner) {
                canReply = true;
            } else if (senderCanReply(sender, conversation, settings, senderBlocked)) {
                boolean answered = all.stream().anyMatch(m -> Message.OWNER.equals(m.getSenderType()));
                Message lastActive = null;
                for (Message message : all) {
                    if (!Message.REJECTED.equals(message.getModerationStatus())) {
                        lastActive = message;
                    }
                }
                boolean senderTurn = answered
                        && lastActive != null
                        && Message.OWNER.equals(lastActive.getSenderType());
                canReply = senderTurn;
            }
        }

        String role = viewerRole(owner, sender);
        boolean participant = owner || sender;
        boolean canEnd = participant && !conversation.isClosed();
        Viewer viewer = new Viewer(role, canReply, canEnd, owner);

        String publicStatus = conversation.isPublished() ? Conversation.PUBLISHED : conversation.getStatus();
        boolean canSeeActualStatus = privileged || context.admin();
        String visibleStatus = canSeeActualStatus ? conversation.getStatus() : publicStatus;
        int pendingMessageCount = pendingCountFor(ownerOrAdmin, sender, pending);

        String profileUrl = profileService.profileUrl(profile);
        ProfileSummary profileSummary = new ProfileSummary(profile.getUsername(), profile.getDisplayName(),
                profile.publicAvatarUrl(), profileUrl);
        String categoryLabel = CATEGORIES.getOrDefault(conversation.getCategory(), "Diğer");
        String publicUrl = properties.baseUrl() + "/" + profile.getUsername() + "/c/" + conversation.getId();

        return new ConversationView(
                conversation.getId(),
                profileSummary,
                conversation.getCategory(),
                categoryLabel,
                visibleStatus,
                conversation.isPinned(),
                conversation.isClosed(),
                conversation.isOwnerReplied(),
                conversation.getCreatedAt(),
                conversation.getLastActivityAt(),
                visible,
                viewer,
                pendingMessageCount,
                blocked,
                publicUrl,
                conversation.isHidden());
    }

    private boolean senderCanReply(boolean sender, Conversation conversation, ProfileSettings settings,
                                   boolean senderBlocked) {
        return sender
                && !conversation.isHidden()
                && settings.isAnonymousMessagesEnabled()
                && !senderBlocked;
    }

    private String viewerRole(boolean owner, boolean sender) {
        if (owner) {
            return "OWNER";
        }
        if (sender) {
            return "ANONYMOUS_SENDER";
        }
        return "VISITOR";
    }

    private int pendingCountFor(boolean ownerOrAdmin, boolean sender, int pending) {
        if (ownerOrAdmin || sender) {
            return pending;
        }
        return 0;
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
            boolean sameUser = userId != null && userId.equals(profile.getUserId());
            return forceOwner || sameUser;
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
