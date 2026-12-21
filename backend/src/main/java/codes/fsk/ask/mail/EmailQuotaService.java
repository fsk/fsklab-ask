package codes.fsk.ask.mail;

import java.time.LocalDate;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EmailQuotaService {

    public static final String VERIFICATION = "EMAIL_VERIFICATION";
    public static final String PASSWORD_RESET = "PASSWORD_RESET";
    public static final String DAILY_EMAIL_REPORT = "DAILY_EMAIL_REPORT";
    public static final String QUOTA_WARNING = "QUOTA_WARNING";

    private final JdbcTemplate jdbc;
    private final MailProperties properties;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean reserveAttempt(String purpose) {
        LocalDate day = LocalDate.now(ZoneOffset.UTC);
        jdbc.update("""
                insert into email_quota_days (day, total_attempts, verification_attempts, reset_attempts)
                values (?, 0, 0, 0)
                on conflict (day) do nothing
                """, day);
        Integer total = jdbc.queryForObject("""
                select total_attempts from email_quota_days where day = ? for update
                """, Integer.class, day);
        Integer verification = jdbc.queryForObject("""
                select verification_attempts from email_quota_days where day = ?
                """, Integer.class, day);
        int currentTotal = total == null ? 0 : total;
        int currentVerification = verification == null ? 0 : verification;
        boolean notificationPurpose = DAILY_EMAIL_REPORT.equals(purpose) || QUOTA_WARNING.equals(purpose);
        int limit = notificationPurpose ? properties.providerDailyLimit() : properties.dailyLimit();
        if (currentTotal >= limit) {
            return false;
        }
        boolean verificationPurpose = VERIFICATION.equals(purpose);
        if (verificationPurpose && currentVerification >= properties.verificationDailyLimit()) {
            return false;
        }
        if (verificationPurpose) {
            jdbc.update("""
                    update email_quota_days
                    set total_attempts = total_attempts + 1,
                        verification_attempts = verification_attempts + 1
                    where day = ?
                    """, day);
        } else if (notificationPurpose) {
            jdbc.update("""
                    update email_quota_days
                    set total_attempts = total_attempts + 1,
                        notification_attempts = notification_attempts + 1
                    where day = ?
                    """, day);
        } else {
            jdbc.update("""
                    update email_quota_days
                    set total_attempts = total_attempts + 1,
                        reset_attempts = reset_attempts + 1
                    where day = ?
                    """, day);
        }
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public QuotaUsage usage(LocalDate day) {
        return jdbc.query("""
                select total_attempts, verification_attempts, reset_attempts, notification_attempts
                from email_quota_days where day = ?
                """, rs -> {
            if (!rs.next()) {
                return new QuotaUsage(0, 0, 0, 0);
            }
            return new QuotaUsage(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4));
        }, day);
    }

    public record QuotaUsage(int totalAttempts, int verificationAttempts, int resetAttempts, int notificationAttempts) {
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public boolean exhausted(String purpose) {
        LocalDate day = LocalDate.now(ZoneOffset.UTC);
        return jdbc.query("""
                select total_attempts, verification_attempts from email_quota_days where day = ?
                """, rs -> {
            if (!rs.next()) {
                return false;
            }
            int total = rs.getInt(1);
            int verification = rs.getInt(2);
            if (total >= properties.dailyLimit()) {
                return true;
            }
            return VERIFICATION.equals(purpose) && verification >= properties.verificationDailyLimit();
        }, day);
    }
}
