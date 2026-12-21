package codes.fsk.ask.mail;

import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.config.AppProperties;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EmailRequestLimiter {

    private final JdbcTemplate jdbc;
    private final EntityManager entityManager;
    private final AppProperties properties;
    private final MailProperties mail;
    public String emailKey(String purpose, String email) {
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        return CryptoUtils.hmacSha256(properties.hmacSecret(), "mail-email:" + purpose + ":" + normalized);
    }

    @Transactional
    public boolean allowIp(String ipKey) {
        Duration window = Duration.ofMinutes(Math.max(1, mail.ipWindowMinutes()));
        return acquire("mail-ip", ipKey, Math.max(1, mail.requestsPerIp()), window, Duration.ZERO);
    }

    @Transactional
    public boolean allowEmail(String bucket, String emailKey) {
        Duration cooldown = Duration.ofSeconds(Math.max(0, mail.emailCooldownSeconds()));
        Duration hour = Duration.ofHours(1);
        lock("mail-limit:" + bucket + ":" + emailKey);
        Instant now = Instant.now();
        Instant hourStart = now.minus(hour);
        Integer recent = jdbc.queryForObject("""
                select count(*) from email_request_events
                where bucket = ? and subject_key = ? and created_at > ?
                """, Integer.class, bucket, emailKey, Timestamp.from(hourStart));
        Timestamp latest = jdbc.query("""
                select max(created_at) from email_request_events
                where bucket = ? and subject_key = ? and created_at > ?
                """, rs -> rs.next() ? rs.getTimestamp(1) : null,
                bucket, emailKey, Timestamp.from(now.minus(cooldown)));
        int count = recent == null ? 0 : recent;
        boolean coolingDown = latest != null && latest.toInstant().isAfter(now.minus(cooldown));
        boolean hourlyExceeded = count >= Math.max(1, mail.emailsPerAddressPerHour());
        if (coolingDown || hourlyExceeded) {
            return false;
        }
        record(bucket, emailKey, now);
        return true;
    }

    private boolean acquire(String bucket, String key, int limit, Duration window, Duration cooldown) {
        lock("mail-limit:" + bucket + ":" + key);
        Instant now = Instant.now();
        Integer count = jdbc.queryForObject("""
                select count(*) from email_request_events
                where bucket = ? and subject_key = ? and created_at > ?
                """, Integer.class, bucket, key, Timestamp.from(now.minus(window)));
        int current = count == null ? 0 : count;
        if (current >= limit) {
            return false;
        }
        record(bucket, key, now);
        return true;
    }

    private void record(String bucket, String key, Instant now) {
        jdbc.update("""
                insert into email_request_events (id, bucket, subject_key, created_at)
                values (?, ?, ?, ?)
                """, UUID.randomUUID(), bucket, key, Timestamp.from(now));
    }

    private void lock(String key) {
        entityManager.createNativeQuery("select pg_advisory_xact_lock(hashtextextended(cast(:key as text), 0))")
                .setParameter("key", key)
                .getSingleResult();
    }
}
