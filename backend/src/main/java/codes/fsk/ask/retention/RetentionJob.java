package codes.fsk.ask.retention;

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

    @Scheduled(cron = "${app.retention.cron:0 20 3 * * *}")
    @Transactional
    public void purge() {
        if (!properties.retention().enabled()) {
            return;
        }
        AppProperties.Retention retention = properties.retention();
        Instant now = Instant.now();
        int deletedConversations = conversations.purgeDeletedBefore(now.minus(retention.deletedConversationDays(), ChronoUnit.DAYS));
        int sessions = anonymousSessions.deleteExpiredUnreferenced(now.minus(1, ChronoUnit.DAYS));
        int profileViews = views.deleteOlderThan(now.minus(retention.profileViewDays(), ChronoUnit.DAYS));
        int notificationCount = notifications.deleteOlderThan(now.minus(retention.notificationDays(), ChronoUnit.DAYS));
        int reportCount = reports.deleteResolvedBefore(now.minus(retention.resolvedReportDays(), ChronoUnit.DAYS));
        int activityCount = activity.deleteOlderThan(LocalDate.now(ZoneOffset.UTC).minusDays(retention.profileViewDays()));
        log.info("Saklama temizliği tamamlandı: konuşma={}, anonim oturum={}, görüntülenme={}, bildirim={}, rapor={}, etkinlik={}",
                deletedConversations, sessions, profileViews, notificationCount, reportCount, activityCount);
    }
}
