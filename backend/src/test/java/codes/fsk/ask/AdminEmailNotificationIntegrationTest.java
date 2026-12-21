package codes.fsk.ask;

import static org.assertj.core.api.Assertions.assertThat;

import codes.fsk.ask.mail.AdminEmailNotificationService;
import codes.fsk.ask.mail.EmailQuotaService;
import codes.fsk.ask.mail.OutboxCipher;
import codes.fsk.ask.support.PostgresIntegrationTest;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "app.admin-emails=baska-yonetici@example.com")
class AdminEmailNotificationIntegrationTest extends PostgresIntegrationTest {

    @Autowired AdminEmailNotificationService notifications;
    @Autowired EmailQuotaService quota;
    @Autowired JdbcTemplate jdbc;
    @Autowired OutboxCipher cipher;

    @BeforeEach
    void reset() {
        jdbc.update("delete from email_outbox");
        jdbc.update("delete from email_quota_days");
    }

    @Test
    void dailyReportCountsDistinctVerificationRecipientsOnce() {
        LocalDate yesterday = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        Instant sentAt = yesterday.atStartOfDay().toInstant(ZoneOffset.UTC).plus(5, ChronoUnit.HOURS);
        insertDelivered(EmailQuotaService.VERIFICATION, "bir@example.com", "SENT", sentAt);
        insertDelivered(EmailQuotaService.VERIFICATION, "BIR@example.com", "SENT", sentAt.plusSeconds(60));
        insertDelivered(EmailQuotaService.VERIFICATION, "iki@example.com", "SENT", sentAt.plusSeconds(120));
        insertDelivered(EmailQuotaService.VERIFICATION, "uc@example.com", "FAILED", sentAt.plusSeconds(180));
        insertDelivered(EmailQuotaService.PASSWORD_RESET, "bir@example.com", "SENT", sentAt.plusSeconds(240));
        insertDelivered(EmailQuotaService.VERIFICATION, "bugun@example.com", "SENT", Instant.now());
        jdbc.update("""
                insert into email_quota_days (day, total_attempts, verification_attempts, reset_attempts)
                values (?, 6, 5, 1)
                """, yesterday);

        notifications.checkNotifications();
        notifications.checkNotifications();

        List<String> reports = contents(EmailQuotaService.DAILY_EMAIL_REPORT);
        assertThat(reports).hasSize(1);
        assertThat(reports.getFirst()).contains("Doğrulama bağlantısı e-postası alan kişi sayısı: 2");
        assertThat(reports.getFirst()).contains("Gönderilen doğrulama bağlantısı e-postası: 3");
        assertThat(reports.getFirst()).contains("Gönderilen şifre sıfırlama e-postası: 1");
        assertThat(reports.getFirst()).contains("Toplam gönderim denemesi: 6");
        assertThat(contents(EmailQuotaService.QUOTA_WARNING)).isEmpty();
        assertThat(jdbc.queryForObject("""
                select recipient from email_outbox where purpose = 'DAILY_EMAIL_REPORT'
                """, String.class)).satisfies(value -> assertThat(cipher.decrypt(value)).isEqualTo("furkankulaksiz68@gmail.com"));
        assertThat(jdbc.queryForObject("""
                select count(*) from email_outbox
                where purpose in ('DAILY_EMAIL_REPORT', 'QUOTA_WARNING')
                """, Integer.class)).isEqualTo(1);
    }

    @Test
    void quotaWarningIsQueuedOnceWhenFiftyEmailsRemain() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        jdbc.update("""
                insert into email_quota_days (day, total_attempts, verification_attempts, reset_attempts)
                values (?, 249, 240, 9)
                """, today);
        notifications.checkNotifications();
        assertThat(contents(EmailQuotaService.QUOTA_WARNING)).isEmpty();

        jdbc.update("update email_quota_days set total_attempts = 250 where day = ?", today);
        notifications.checkNotifications();
        notifications.checkNotifications();

        List<String> warnings = contents(EmailQuotaService.QUOTA_WARNING);
        assertThat(warnings).hasSize(1);
        assertThat(warnings.getFirst()).contains("Kullanılan gönderim denemesi: 250");
        assertThat(warnings.getFirst()).contains("Kalan gönderim hakkı: 50");
        assertThat(warnings.getFirst()).contains("Brevo günlük sınırı: 300");
        assertThat(jdbc.queryForList("""
                select recipient from email_outbox where purpose = 'QUOTA_WARNING'
                """, String.class))
                .extracting(cipher::decrypt)
                .containsExactly("furkankulaksiz68@gmail.com");
    }

    @Test
    void notificationCanUseQuotaAboveUserLimitAndIsCountedSeparately() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        jdbc.update("""
                insert into email_quota_days (day, total_attempts, verification_attempts, reset_attempts)
                values (?, 290, 260, 30)
                """, today);

        assertThat(quota.reserveAttempt(EmailQuotaService.VERIFICATION)).isFalse();
        assertThat(quota.reserveAttempt(EmailQuotaService.PASSWORD_RESET)).isFalse();
        assertThat(quota.reserveAttempt(EmailQuotaService.QUOTA_WARNING)).isTrue();

        EmailQuotaService.QuotaUsage usage = quota.usage(today);
        assertThat(usage.totalAttempts()).isEqualTo(291);
        assertThat(usage.notificationAttempts()).isEqualTo(1);
        assertThat(usage.resetAttempts()).isEqualTo(30);

        jdbc.update("update email_quota_days set total_attempts = 300 where day = ?", today);
        assertThat(quota.reserveAttempt(EmailQuotaService.DAILY_EMAIL_REPORT)).isFalse();
    }

    private void insertDelivered(String purpose, String recipient, String status, Instant at) {
        String hash = codes.fsk.ask.common.CryptoUtils.hmacSha256(
                "local-development-hmac-secret-change-me",
                "mail-recipient:" + recipient.toLowerCase());
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into email_outbox (
                    id, purpose, recipient, delivery_key, status, attempts,
                    next_attempt_at, created_at, updated_at, sent_at, recipient_hash
                ) values (?, ?, ?, ?, ?, 1, ?, ?, ?, ?, ?)
                """,
                id, purpose, cipher.encrypt("redacted"), "fixture:" + id, status,
                Timestamp.from(at), Timestamp.from(at), Timestamp.from(at),
                "SENT".equals(status) ? Timestamp.from(at) : null,
                hash);
    }

    private List<String> contents(String purpose) {
        return jdbc.query("""
                select text_content from email_outbox where purpose = ? order by created_at
                """, (rs, row) -> cipher.decrypt(rs.getString(1)), purpose);
    }
}
