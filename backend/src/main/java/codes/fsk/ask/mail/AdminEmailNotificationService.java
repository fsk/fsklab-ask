package codes.fsk.ask.mail;

import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.mail.EmailQuotaService.QuotaUsage;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminEmailNotificationService {

    private static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final JdbcTemplate jdbc;
    private final EmailOutboxService outbox;
    private final EmailQuotaService quota;
    private final EmailTemplates templates;
    private final MailProperties mail;
    private final AppProperties properties;

    @Scheduled(
            fixedDelayString = "${app.mail.notification-check-ms:60000}",
            initialDelayString = "${app.mail.notification-initial-delay-ms:15000}")
    @Transactional
    public void checkNotifications() {
        if (!mail.enabled() && !outbox.localCaptureEnabled()) {
            return;
        }
        Set<String> recipients = notificationRecipients();
        if (recipients.isEmpty()) {
            log.debug("E-posta bildirimleri için alıcı adresi tanımlı değil.");
            return;
        }
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        enqueueDailyReport(today.minusDays(1), recipients);
        enqueueQuotaWarning(today, recipients);
    }

    private void enqueueDailyReport(LocalDate day, Set<String> recipients) {
        Instant start = day.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant end = day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        DeliveryStats verification = deliveryStats(EmailQuotaService.VERIFICATION, start, end);
        DeliveryStats reset = deliveryStats(EmailQuotaService.PASSWORD_RESET, start, end);
        QuotaUsage usage = quota.usage(day);
        int providerLimit = mail.providerDailyLimit();
        int remaining = Math.max(0, providerLimit - usage.totalAttempts());
        String formattedDay = DAY_FORMAT.format(day);
        String details = """
                Doğrulama bağlantısı e-postası alan kişi sayısı: %d
                Gönderilen doğrulama bağlantısı e-postası: %d
                Gönderilen şifre sıfırlama e-postası: %d
                Gönderim sonucu belirsiz kalan e-posta: %d
                Toplam gönderim denemesi: %d
                Brevo günlük sınırı: %d
                Gün sonunda kalan gönderim hakkı: %d

                Kişi sayısı, aynı adrese yapılan tekrar gönderimleri bir kez sayar.
                Gönderim denemeleri yeniden denemeleri ve yönetici bildirimlerini de içerir.
                Günler UTC saatine göre hesaplanır. UTC günü Türkiye saatiyle 03:00'te başlar.
                """.formatted(
                verification.recipients(),
                verification.sent(),
                reset.sent(),
                verification.unknown() + reset.unknown(),
                usage.totalAttempts(),
                providerLimit,
                remaining).strip();
        for (String recipient : recipients) {
            String key = deliveryKey("daily-report", day, recipient);
            EmailMessage message = templates.dailyReport(recipient, formattedDay, details);
            outbox.enqueue(EmailQuotaService.DAILY_EMAIL_REPORT, key, message);
        }
    }

    private void enqueueQuotaWarning(LocalDate day, Set<String> recipients) {
        QuotaUsage usage = quota.usage(day);
        int providerLimit = mail.providerDailyLimit();
        int remaining = Math.max(0, providerLimit - usage.totalAttempts());
        int threshold = mail.quotaWarningRemaining();
        if (remaining > threshold) {
            return;
        }
        String details = """
                Tarih: %s (UTC)
                Kullanılan gönderim denemesi: %d
                Kalan gönderim hakkı: %d
                Brevo günlük sınırı: %d

                Kalan hak, bu uyarı e-postasının gönderiminden önceki durumu gösterir.
                Günlük sınır UTC gününe göre izlenir.
                """.formatted(DAY_FORMAT.format(day), usage.totalAttempts(), remaining, providerLimit).strip();
        for (String recipient : recipients) {
            String key = deliveryKey("quota-warning", day, recipient);
            EmailMessage message = templates.quotaWarning(recipient, details);
            outbox.enqueue(EmailQuotaService.QUOTA_WARNING, key, message);
        }
    }

    private DeliveryStats deliveryStats(String purpose, Instant start, Instant end) {
        return jdbc.query("""
                select
                    count(*) filter (where status in ('SENT', 'CAPTURED')) as sent,
                    count(distinct recipient_hash) filter (where status in ('SENT', 'CAPTURED')) as recipients,
                    count(*) filter (where status = 'UNKNOWN') as unknown
                from email_outbox
                where purpose = ?
                  and coalesce(sent_at, created_at) >= ?
                  and coalesce(sent_at, created_at) < ?
                """, rs -> {
            rs.next();
            return new DeliveryStats(rs.getInt("sent"), rs.getInt("recipients"), rs.getInt("unknown"));
        }, purpose, Timestamp.from(start), Timestamp.from(end));
    }

    private Set<String> notificationRecipients() {
        String configured = mail.notificationRecipients();
        Set<String> recipients = new LinkedHashSet<>();
        if (configured == null || configured.isBlank()) {
            return recipients;
        }
        Arrays.stream(configured.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> value.toLowerCase(Locale.ROOT))
                .forEach(recipients::add);
        return recipients;
    }

    private String deliveryKey(String kind, LocalDate day, String recipient) {
        String recipientKey = CryptoUtils.hmacSha256(properties.hmacSecret(), "admin-notification:" + recipient);
        return kind + ":" + day + ":" + recipientKey.substring(0, 32);
    }

    private record DeliveryStats(int sent, int recipients, int unknown) {
    }
}
