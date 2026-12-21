package codes.fsk.ask.mail;

import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.config.AppProperties;
import java.sql.Timestamp;
import java.util.Locale;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EmailOutboxService {

    private final JdbcTemplate jdbc;
    private final OutboxCipher cipher;
    private final MailProperties mail;
    private final AppProperties properties;

    public boolean localCaptureEnabled() {
        return !mail.enabled() && !properties.production();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(String purpose, String deliveryKey, EmailMessage message) {
        if (!mail.enabled() && !localCaptureEnabled()) {
            return;
        }
        Instant now = Instant.now();
        String status = localCaptureEnabled() ? "CAPTURED" : "PENDING";
        String normalizedRecipient = message.recipient().trim().toLowerCase(Locale.ROOT);
        String recipientHash = CryptoUtils.hmacSha256(properties.hmacSecret(), "mail-recipient:" + normalizedRecipient);
        jdbc.update("""
                insert into email_outbox (
                    id, purpose, recipient, subject, html_content, text_content,
                    delivery_key, status, attempts, next_attempt_at, created_at, updated_at, recipient_hash
                ) values (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?)
                on conflict (delivery_key) do nothing
                """,
                UUID.randomUUID(),
                purpose,
                cipher.encrypt(message.recipient()),
                cipher.encrypt(message.subject()),
                cipher.encrypt(message.htmlContent()),
                cipher.encrypt(message.textContent()),
                deliveryKey,
                status,
                Timestamp.from(now),
                Timestamp.from(now),
                Timestamp.from(now),
                recipientHash);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<ClaimedEmail> claim(int limit) {
        Instant now = Instant.now();
        Instant stale = now.minusSeconds(120);
        jdbc.update("""
                update email_outbox
                set status = 'UNKNOWN', last_error = 'INTERRUPTED', updated_at = ?,
                    subject = null, html_content = null, text_content = null,
                    recipient = ?
                where status = 'SENDING' and updated_at < ?
                """, Timestamp.from(now), cipher.encrypt("redacted"), Timestamp.from(stale));

        List<UUID> ids = jdbc.query("""
                select id from email_outbox
                where status = 'PENDING' and next_attempt_at <= ?
                order by
                    case when purpose in ('DAILY_EMAIL_REPORT', 'QUOTA_WARNING') then 0 else 1 end,
                    created_at
                limit ?
                for update skip locked
                """, (rs, row) -> rs.getObject(1, UUID.class), Timestamp.from(now), limit);
        return ids.stream().map(id -> {
            jdbc.update("update email_outbox set status = 'SENDING', updated_at = ? where id = ?",
                    Timestamp.from(now), id);
            return jdbc.queryForObject("""
                    select id, purpose, recipient, subject, html_content, text_content, attempts
                    from email_outbox where id = ?
                    """, (rs, row) -> new ClaimedEmail(
                    rs.getObject("id", UUID.class),
                    rs.getString("purpose"),
                    cipher.decrypt(rs.getString("recipient")),
                    cipher.decrypt(rs.getString("subject")),
                    cipher.decrypt(rs.getString("html_content")),
                    cipher.decrypt(rs.getString("text_content")),
                    rs.getInt("attempts")), id);
        }).toList();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markSendingAttempt(UUID id) {
        jdbc.update("update email_outbox set attempts = attempts + 1, updated_at = ? where id = ?",
                Timestamp.from(Instant.now()), id);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finish(UUID id, String status, String error) {
        Instant now = Instant.now();
        jdbc.update("""
                update email_outbox
                set status = ?, last_error = ?, updated_at = ?,
                    sent_at = case when ? = 'SENT' then ? else sent_at end,
                    subject = null, html_content = null, text_content = null,
                    recipient = ?
                where id = ?
                """, status, error, Timestamp.from(now), status, Timestamp.from(now),
                cipher.encrypt("redacted"), id);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void retryLater(UUID id, String error, Instant nextAttempt) {
        jdbc.update("""
                update email_outbox
                set status = 'PENDING', last_error = ?, next_attempt_at = ?, updated_at = ?
                where id = ? and status = 'SENDING'
                """, error, Timestamp.from(nextAttempt), Timestamp.from(Instant.now()), id);
    }

    public record ClaimedEmail(
            UUID id,
            String purpose,
            String recipient,
            String subject,
            String htmlContent,
            String textContent,
            int attempts
    ) {
        public EmailMessage message() {
            return new EmailMessage(recipient, subject, htmlContent, textContent);
        }
    }
}
