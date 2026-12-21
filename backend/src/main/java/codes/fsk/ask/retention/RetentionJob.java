package codes.fsk.ask.retention;

import codes.fsk.ask.conversation.IdempotencyRepository;
import codes.fsk.ask.analytics.AnalyticsRepositories.ProfileViewRepository;
import codes.fsk.ask.analytics.AnalyticsRepositories.UserActivityRepository;
import codes.fsk.ask.anonymous.AnonymousSessionRepository;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.conversation.ConversationRepository;
import codes.fsk.ask.moderation.ReportRepository;
import codes.fsk.ask.notification.NotificationRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class RetentionJob {

    private final AppProperties properties;
    private final ConversationRepository conversations;
    private final AnonymousSessionRepository anonymousSessions;
    private final ProfileViewRepository views;
    private final NotificationRepository notifications;
    private final ReportRepository reports;
    private final UserActivityRepository activity;
    private final IdempotencyRepository idempotency;

    @Scheduled(cron = "${app.retention.cron:0 20 3 * * *}")
    @Transactional
    public void purge() {
        if (!properties.retention().enabled()) {
            return;
        }
        AppProperties.Retention retention = properties.retention();
        Instant now = Instant.now();
        Instant deletedConversationCutoff = now.minus(retention.deletedConversationDays(), ChronoUnit.DAYS);
        Instant expiredSessionCutoff = now.minus(1, ChronoUnit.DAYS);
        Instant profileViewCutoff = now.minus(retention.profileViewDays(), ChronoUnit.DAYS);
        Instant notificationCutoff = now.minus(retention.notificationDays(), ChronoUnit.DAYS);
        Instant reportCutoff = now.minus(retention.resolvedReportDays(), ChronoUnit.DAYS);
        LocalDate activityCutoff = LocalDate.now(ZoneOffset.UTC).minusDays(retention.profileViewDays());
        Instant idempotencyCutoff = now.minus(7, ChronoUnit.DAYS);

        int deletedConversations = conversations.purgeDeletedBefore(deletedConversationCutoff);
        int sessions = anonymousSessions.deleteExpiredUnreferenced(expiredSessionCutoff);
        int profileViews = views.deleteOlderThan(profileViewCutoff);
        int notificationCount = notifications.deleteOlderThan(notificationCutoff);
        int reportCount = reports.deleteResolvedBefore(reportCutoff);
        int activityCount = activity.deleteOlderThan(activityCutoff);
        int idempotencyCount = idempotency.deleteOlderThan(idempotencyCutoff);
        log.info("Saklama temizliği tamamlandı: konuşma={}, anonim oturum={}, görüntülenme={}, bildirim={}, rapor={}, etkinlik={}, istek anahtarı={}",
                deletedConversations, sessions, profileViews, notificationCount, reportCount, activityCount, idempotencyCount);
    }
}
