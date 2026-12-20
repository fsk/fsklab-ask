package codes.fsk.ask.admin;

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
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminController {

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

    public AdminController(CurrentUser currentUser, UserRepository users, AnonymousSessionRepository anonymousSessions,
                           MessageRepository messages, ConversationRepository conversations, ShareEventRepository shares,
                           UserActivityRepository activity, ReportRepository reports,
                           ConversationService conversationService, ProfileRepository profiles) {
        this.currentUser = currentUser;
        this.users = users;
        this.anonymousSessions = anonymousSessions;
        this.messages = messages;
        this.conversations = conversations;
        this.shares = shares;
        this.activity = activity;
        this.reports = reports;
        this.conversationService = conversationService;
        this.profiles = profiles;
    }

    public record ReportView(UUID id, UUID conversationId, UUID messageId, String reason, String details,
                             String reporterType, String status, String resolutionNote, Instant createdAt,
                             String username, String conversationStatus) {}

    public record ResolveRequest(String status, String note, Boolean hideConversation) {}

    @GetMapping("/api/admin/metrics")
    @Transactional(readOnly = true)
    public Map<String, Object> metrics() {
        currentUser.requireAdmin();
        Instant startOfDay = LocalDate.now(ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant since14 = Instant.now().minus(14, ChronoUnit.DAYS);

        long totalConversations = conversations.countByStatusNot(Conversation.DELETED);
        long answered = conversations.countByOwnerRepliedAndStatusNot(true, Conversation.DELETED);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dailyActiveUsers", activity.countByActivityOn(LocalDate.now(ZoneOffset.UTC)));
        result.put("registeredUsers", users.countActive());
        result.put("newUsersToday", users.countCreatedSince(startOfDay));
        result.put("anonymousSessions", anonymousSessions.count());
        result.put("anonymousSessionsToday", anonymousSessions.countByCreatedAtGreaterThanEqual(startOfDay));
        result.put("activeAnonymousSessionsToday", anonymousSessions.countActiveSince(startOfDay));
        result.put("dailyMessages", messages.countByCreatedAtGreaterThanEqual(startOfDay));
        result.put("totalConversations", totalConversations);
        result.put("publishedConversations", conversations.countPublished());
        result.put("conversationReplyRate", totalConversations == 0 ? 0.0 : Math.round((answered * 10000.0) / totalConversations) / 100.0);
        result.put("shareActions", shares.count());
        result.put("shareActionsToday", shares.countByCreatedAtGreaterThanEqual(startOfDay));
        result.put("openReports", reports.countByStatus("OPEN"));

        List<Map<String, Object>> activityDays = new ArrayList<>();
        for (Object[] row : activity.daily(LocalDate.now(ZoneOffset.UTC).minusDays(13))) {
            activityDays.add(Map.of("day", String.valueOf(row[0]), "count", ((Number) row[1]).longValue()));
        }
        result.put("activeUsersLast14Days", activityDays);

        List<Map<String, Object>> shareDays = new ArrayList<>();
        for (Object[] row : shares.daily(since14)) {
            shareDays.add(Map.of("day", String.valueOf(row[0]), "count", ((Number) row[1]).longValue()));
        }
        result.put("sharesLast14Days", shareDays);
        return result;
    }

    @GetMapping("/api/admin/reports")
    @Transactional(readOnly = true)
    public List<ReportView> listReports(@RequestParam(defaultValue = "OPEN") String status) {
        currentUser.requireAdmin();
        List<Report> list = "ALL".equalsIgnoreCase(status)
                ? reports.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 100))
                : reports.findByStatusOrderByCreatedAtDesc(status.toUpperCase(), PageRequest.of(0, 100));
        return list.stream().map(this::view).toList();
    }

    @GetMapping("/api/admin/conversations/{id}")
    public ConversationView conversation(@PathVariable UUID id) {
        currentUser.requireAdmin();
        return conversationService.adminView(id);
    }

    @PostMapping("/api/admin/conversations/{id}/hide")
    public ConversationView hide(@PathVariable UUID id) {
        currentUser.requireAdmin();
        conversationService.adminHide(id);
        return conversationService.adminView(id);
    }

    @PostMapping("/api/admin/reports/{id}/resolve")
    @Transactional
    public ReportView resolve(@PathVariable UUID id, @RequestBody ResolveRequest request) {
        currentUser.requireAdmin();
        Report report = reports.findById(id).orElseThrow(() -> ApiException.notFound("Bildirim bulunamadı."));
        String status = request == null || request.status() == null ? "RESOLVED" : request.status();
        if (!Set.of("RESOLVED", "DISMISSED", "OPEN").contains(status)) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Geçersiz bildirim durumu.");
        }
        String note = request == null ? null : request.note();
        if (note != null && note.length() > 500) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Not en fazla 500 karakter olabilir.");
        }
        if ("OPEN".equals(status)) {
            report.resolve("OPEN", note);
        } else {
            report.resolve(status, note);
        }
        reports.save(report);
        if (request != null && Boolean.TRUE.equals(request.hideConversation())) {
            conversationService.adminHide(report.getConversationId());
        }
        return view(report);
    }

    private ReportView view(Report report) {
        Conversation conversation = conversations.findById(report.getConversationId()).orElse(null);
        String username = null;
        String conversationStatus = null;
        if (conversation != null) {
            conversationStatus = conversation.getStatus();
            username = profiles.findById(conversation.getProfileId()).map(Profile::getUsername).orElse(null);
        }
        return new ReportView(report.getId(), report.getConversationId(), report.getMessageId(), report.getReason(),
                report.getDetails(), report.getReporterType(), report.getStatus(), report.getResolutionNote(),
                report.getCreatedAt(), username, conversationStatus);
    }
}
