package codes.fsk.ask.admin;

import codes.fsk.ask.admin.AdminDtos.ReportView;
import codes.fsk.ask.admin.AdminDtos.ResolveRequest;
import codes.fsk.ask.analytics.AnalyticsRepositories.ShareEventRepository;
import codes.fsk.ask.analytics.AnalyticsRepositories.UserActivityRepository;
import codes.fsk.ask.anonymous.AnonymousSessionRepository;
import codes.fsk.ask.auth.CurrentUser;
import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.conversation.Conversation;
import codes.fsk.ask.conversation.ConversationDtos.ConversationView;
import codes.fsk.ask.conversation.ConversationRepository;
import codes.fsk.ask.conversation.ConversationService;
import codes.fsk.ask.conversation.MessageRepository;
import codes.fsk.ask.moderation.Report;
import codes.fsk.ask.moderation.ReportRepository;
import codes.fsk.ask.profile.Profile;
import codes.fsk.ask.profile.ProfileRepository;
import codes.fsk.ask.user.UserRepository;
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
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminService {

    private static final Set<String> RESOLUTION_STATUSES = Set.of("RESOLVED", "DISMISSED", "OPEN");

    private final CurrentUser currentUser;
    private final UserRepository users;
    private final AnonymousSessionRepository anonymousSessions;
    private final MessageRepository messages;
    private final ConversationRepository conversations;
    private final ShareEventRepository shares;
    private final UserActivityRepository activity;
    private final ReportRepository reports;
    private final ConversationService conversationService;
    private final ProfileRepository profiles;

    @Transactional(readOnly = true)
    public Map<String, Object> metrics() {
        currentUser.requireAdmin();
        Instant startOfDay = LocalDate.now(ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant since14 = Instant.now().minus(14, ChronoUnit.DAYS);

        long totalConversations = conversations.countByStatusNot(Conversation.DELETED);
        long answered = conversations.countByOwnerRepliedAndStatusNot(true, Conversation.DELETED);
        double conversationReplyRate = totalConversations == 0
                ? 0.0
                : Math.round((answered * 10000.0) / totalConversations) / 100.0;

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        long dailyActiveUsers = activity.countByActivityOn(today);
        long registeredUsers = users.countActive();
        long newUsersToday = users.countCreatedSince(startOfDay);
        long anonymousSessionCount = anonymousSessions.count();
        long anonymousSessionsToday = anonymousSessions.countByCreatedAtGreaterThanEqual(startOfDay);
        long activeAnonymousSessionsToday = anonymousSessions.countActiveSince(startOfDay);
        long dailyMessages = messages.countByCreatedAtGreaterThanEqual(startOfDay);
        long publishedConversations = conversations.countPublished();
        long shareActions = shares.count();
        long shareActionsToday = shares.countByCreatedAtGreaterThanEqual(startOfDay);
        long openReports = reports.countByStatus("OPEN");
        List<Map<String, Object>> activeUsersLast14Days = activityDays();
        List<Map<String, Object>> sharesLast14Days = shareDays(since14);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dailyActiveUsers", dailyActiveUsers);
        result.put("registeredUsers", registeredUsers);
        result.put("newUsersToday", newUsersToday);
        result.put("anonymousSessions", anonymousSessionCount);
        result.put("anonymousSessionsToday", anonymousSessionsToday);
        result.put("activeAnonymousSessionsToday", activeAnonymousSessionsToday);
        result.put("dailyMessages", dailyMessages);
        result.put("totalConversations", totalConversations);
        result.put("publishedConversations", publishedConversations);
        result.put("conversationReplyRate", conversationReplyRate);
        result.put("shareActions", shareActions);
        result.put("shareActionsToday", shareActionsToday);
        result.put("openReports", openReports);
        result.put("activeUsersLast14Days", activeUsersLast14Days);
        result.put("sharesLast14Days", sharesLast14Days);
        return result;
    }

    private List<Map<String, Object>> activityDays() {
        List<Map<String, Object>> activityDays = new ArrayList<>();
        LocalDate since = LocalDate.now(ZoneOffset.UTC).minusDays(13);
        for (Object[] row : activity.daily(since)) {
            String day = String.valueOf(row[0]);
            long count = ((Number) row[1]).longValue();
            activityDays.add(Map.of("day", day, "count", count));
        }
        return activityDays;
    }

    private List<Map<String, Object>> shareDays(Instant since) {
        List<Map<String, Object>> shareDays = new ArrayList<>();
        for (Object[] row : shares.daily(since)) {
            String day = String.valueOf(row[0]);
            long count = ((Number) row[1]).longValue();
            shareDays.add(Map.of("day", day, "count", count));
        }
        return shareDays;
    }

    @Transactional(readOnly = true)
    public List<ReportView> listReports(String status) {
        currentUser.requireAdmin();
        boolean allStatuses = "ALL".equalsIgnoreCase(status);
        PageRequest page = PageRequest.of(0, 100);
        List<Report> list;
        if (allStatuses) {
            list = reports.findAllByOrderByCreatedAtDesc(page);
        } else {
            String normalizedStatus = status.toUpperCase();
            list = reports.findByStatusOrderByCreatedAtDesc(normalizedStatus, page);
        }

        Set<UUID> conversationIds = list.stream().map(Report::getConversationId).collect(Collectors.toSet());
        Map<UUID, Conversation> conversationMap = loadConversations(conversationIds);
        Set<UUID> profileIds = conversationMap.values().stream().map(Conversation::getProfileId)
                .collect(Collectors.toSet());
        Map<UUID, Profile> profileMap = loadProfiles(profileIds);
        return list.stream().map(report -> view(report, conversationMap, profileMap)).toList();
    }

    private Map<UUID, Conversation> loadConversations(Set<UUID> conversationIds) {
        if (conversationIds.isEmpty()) {
            return Map.of();
        }
        return conversations.findAllById(conversationIds).stream()
                .collect(Collectors.toMap(Conversation::getId, conversation -> conversation));
    }

    private Map<UUID, Profile> loadProfiles(Set<UUID> profileIds) {
        if (profileIds.isEmpty()) {
            return Map.of();
        }
        return profiles.findAllById(profileIds).stream()
                .collect(Collectors.toMap(Profile::getId, profile -> profile));
    }

    public ConversationView conversation(UUID id) {
        currentUser.requireAdmin();
        return conversationService.adminView(id);
    }

    public ConversationView hide(UUID id) {
        currentUser.requireAdmin();
        conversationService.adminHide(id);
        return conversationService.adminView(id);
    }

    @Transactional
    public ReportView resolve(UUID id, ResolveRequest request) {
        currentUser.requireAdmin();
        Report report = reports.findById(id).orElseThrow(() -> ApiException.notFound("Bildirim bulunamadı."));
        boolean statusMissing = request == null || request.status() == null;
        String status = statusMissing ? "RESOLVED" : request.status();
        if (!RESOLUTION_STATUSES.contains(status)) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Geçersiz bildirim durumu.");
        }
        boolean requestMissing = request == null;
        String note = requestMissing ? null : request.note();
        boolean noteTooLong = note != null && note.length() > 500;
        if (noteTooLong) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Not en fazla 500 karakter olabilir.");
        }
        report.resolve(status, note);
        reports.save(report);
        boolean hideConversation = request != null && Boolean.TRUE.equals(request.hideConversation());
        if (hideConversation) {
            UUID conversationId = report.getConversationId();
            conversationService.adminHide(conversationId);
        }
        return view(report);
    }

    private ReportView view(Report report) {
        Conversation conversation = conversations.findById(report.getConversationId()).orElse(null);
        boolean conversationMissing = conversation == null;
        Map<UUID, Conversation> conversationMap = conversationMissing
                ? Map.of()
                : Map.of(conversation.getId(), conversation);
        Map<UUID, Profile> profileMap = Map.of();
        if (conversation != null) {
            profileMap = profiles.findById(conversation.getProfileId())
                    .map(profile -> Map.of(profile.getId(), profile))
                    .orElse(Map.of());
        }
        return view(report, conversationMap, profileMap);
    }

    private ReportView view(Report report, Map<UUID, Conversation> conversationMap, Map<UUID, Profile> profileMap) {
        Conversation conversation = conversationMap.get(report.getConversationId());
        String username = null;
        String conversationStatus = null;
        if (conversation != null) {
            conversationStatus = conversation.getStatus();
            Profile profile = profileMap.get(conversation.getProfileId());
            boolean profileMissing = profile == null;
            username = profileMissing ? null : profile.getUsername();
        }
        return new ReportView(report.getId(), report.getConversationId(), report.getMessageId(), report.getReason(),
                report.getDetails(), report.getReporterType(), report.getStatus(), report.getResolutionNote(),
                report.getCreatedAt(), username, conversationStatus);
    }
}
