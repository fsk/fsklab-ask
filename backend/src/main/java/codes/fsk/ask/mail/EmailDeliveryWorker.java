package codes.fsk.ask.mail;

import codes.fsk.ask.mail.EmailDeliveryResult.Outcome;
import codes.fsk.ask.mail.EmailOutboxService.ClaimedEmail;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
@RequiredArgsConstructor
@Slf4j
public class EmailDeliveryWorker {

    private static final int MAX_ATTEMPTS = 3;

    private final EmailOutboxService outbox;
    private final EmailSender sender;
    private final EmailQuotaService quota;
    private final MailProperties properties;

    @Scheduled(fixedDelayString = "${app.mail.worker-delay-ms:2000}", initialDelayString = "${app.mail.worker-initial-delay-ms:2000}")
    public void deliverPending() {
        if (!properties.workerEnabled() || !properties.enabled()) {
            return;
        }
        processBatch();
    }

    public void processBatch() {
        List<ClaimedEmail> claimed = outbox.claim(10);
        for (ClaimedEmail email : claimed) {
            deliver(email);
        }
    }

    private void deliver(ClaimedEmail email) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("E-posta gönderimi veritabanı işlemi içinde yapılamaz.");
        }
        int attempts = email.attempts();
        while (true) {
            boolean reserved = quota.reserveAttempt(email.purpose());
            if (!reserved) {
                outbox.finish(email.id(), "FAILED", "DAILY_QUOTA_EXHAUSTED");
                log.warn("Günlük e-posta kotası dolduğu için gönderim ertelendi: amaç={}", email.purpose());
                return;
            }
            attempts++;
            outbox.markSendingAttempt(email.id());
            EmailDeliveryResult result = sender.send(email.message());
            if (result.outcome() == Outcome.SENT) {
                outbox.finish(email.id(), "SENT", null);
                return;
            }
            boolean retry = result.retryableWithoutDuplicateRisk() && attempts < MAX_ATTEMPTS;
            if (retry) {
                pause(attempts);
                continue;
            }
            String status = switch (result.outcome()) {
                case TIMEOUT, SERVER_ERROR -> "UNKNOWN";
                default -> "FAILED";
            };
            outbox.finish(email.id(), status, result.errorCode());
            return;
        }
    }

    private void pause(int attempts) {
        try {
            Thread.sleep(Math.min(2000L, 250L * attempts));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
