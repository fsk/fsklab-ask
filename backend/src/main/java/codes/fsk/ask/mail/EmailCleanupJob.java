package codes.fsk.ask.mail;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Slf4j
public class EmailCleanupJob {

    private final JdbcTemplate jdbc;

    @Scheduled(cron = "${app.mail.cleanup-cron:0 40 * * * *}")
    @Transactional
    public void cleanup() {
        Instant now = Instant.now();
        Instant tokenCutoff = now.minus(2, ChronoUnit.DAYS);
        Instant eventCutoff = now.minus(1, ChronoUnit.DAYS);
        Instant outboxCutoff = now.minus(7, ChronoUnit.DAYS);
        LocalDate quotaCutoff = LocalDate.now(ZoneOffset.UTC).minusDays(30);

        int tokens = jdbc.update("""
                delete from auth_tokens
                where id in (
                    select id from auth_tokens
                    where expires_at < ?
                       or (consumed_at is not null and consumed_at < ?)
                       or (invalidated_at is not null and invalidated_at < ?)
                    order by expires_at
                    limit 1000
                )
                """, Timestamp.from(tokenCutoff), Timestamp.from(tokenCutoff), Timestamp.from(tokenCutoff));
        int pending = jdbc.update("""
                delete from pending_registrations
                where id in (
                    select p.id from pending_registrations p
                    where p.expires_at < ?
                      and not exists (select 1 from auth_tokens t where t.pending_registration_id = p.id)
                    order by p.expires_at
                    limit 1000
                )
                """, Timestamp.from(tokenCutoff));
        int completed = jdbc.update("""
                delete from pending_registrations
                where id in (
                    select p.id from pending_registrations p
                    where p.completed_at is not null and p.completed_at < ?
                      and not exists (select 1 from auth_tokens t where t.pending_registration_id = p.id)
                    limit 1000
                )
                """, Timestamp.from(tokenCutoff));
        int events = jdbc.update("""
                delete from email_request_events
                where id in (
                    select id from email_request_events where created_at < ? order by created_at limit 5000
                )
                """, Timestamp.from(eventCutoff));
        int messages = jdbc.update("""
                delete from email_outbox
                where id in (
                    select id from email_outbox
                    where created_at < ? and status <> 'PENDING' and status <> 'SENDING'
                    order by created_at
                    limit 1000
                )
                """, Timestamp.from(outboxCutoff));
        int quota = jdbc.update("delete from email_quota_days where day < ?", quotaCutoff);
        log.info("E-posta temizliği tamamlandı: token={}, bekleyen kayıt={}, tamamlanan kayıt={}, istek={}, ileti={}, kota={}",
                tokens, pending, completed, events, messages, quota);
    }
}
