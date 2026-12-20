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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class RetentionJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

    private final AppProperties properties;
    private final ConversationRepository conversations;
    private final AnonymousSessionRepository anonymousSessions;
    private final ProfileViewRepository views;
    private final NotificationRepository notifications;
    private final ReportRepository reports;
    private final UserActivityRepository activity;

    public RetentionJob(AppProperties properties, ConversationRepository conversations,
                        AnonymousSessionRepository anonymousSessions, ProfileViewRepository views,
                        NotificationRepository notifications, ReportRepository reports,
                        UserActivityRepository activity) {
        this.properties = properties;
        this.conversations = conversations;
        this.anonymousSessions = anonymousSessions;
        this.views = views;
        this.notifications = notifications;
        this.reports = reports;
        this.activity = activity;
    }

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
