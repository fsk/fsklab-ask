package codes.fsk.ask.mail;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.mail")
public record MailProperties(
        boolean enabled,
        String apiKey,
        String apiUrl,
        String fromAddress,
        String fromName,
        Duration connectTimeout,
        Duration readTimeout,
        int dailyLimit,
        int providerDailyLimit,
        int quotaWarningRemaining,
        String notificationRecipients,
        int passwordResetReserve,
        int emailCooldownSeconds,
        int emailsPerAddressPerHour,
        int requestsPerIp,
        int ipWindowMinutes,
        boolean workerEnabled
) {
    public boolean configured() {
        boolean keyPresent = apiKey != null && !apiKey.isBlank();
        boolean senderPresent = fromAddress != null && !fromAddress.isBlank();
        return enabled && keyPresent && senderPresent;
    }

    public int verificationDailyLimit() {
        return Math.max(0, dailyLimit - passwordResetReserve);
    }
}
