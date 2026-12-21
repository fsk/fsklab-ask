package codes.fsk.ask.config;

import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String publicBaseUrl,
        String environment,
        String frontendDir,
        String uploadDir,
        boolean cookieSecure,
        String hmacSecret,
        String adminEmails,
        Auth auth,
        AnonymousSession anonymousSession,
        Retention retention,
        Limits limits,
        RateLimit rateLimit,
        Moderation moderation,
        Captcha captcha
) {
    public record Auth(boolean devLoginEnabled) {}

    public record AnonymousSession(int ttlDays, int maxLifetimeDays) {
        public Duration ttl() {
            return Duration.ofDays(ttlDays);
        }

        public Duration maxLifetime() {
            return Duration.ofDays(maxLifetimeDays);
        }
    }

    public record Retention(
            boolean enabled,
            int deletedConversationDays,
            int profileViewDays,
            int notificationDays,
            int resolvedReportDays
    ) {}

    public record Limits(int messageMaxLength, int messageMinLength, int biographyMaxLength) {}

    public record RateLimit(
            boolean enabled,
            int messagesPerSessionPerHour,
            int messagesPerIpPerHour,
            int reportsPerIpPerHour,
            int authPerIpPerHour,
            int viewsPerIpPerMinute
    ) {}

    public record Moderation(
            boolean profanityEnabled,
            String profanityAction,
            String extraProfanityWords,
            int spamDuplicateWindowMinutes
    ) {}

    public record Captcha(
            boolean enabled,
            String provider,
            String siteKey,
            String secretKey,
            boolean alwaysRequired,
            int suspiciousThreshold
    ) {
        public boolean usable() {
            return enabled && secretKey != null && !secretKey.isBlank() && siteKey != null && !siteKey.isBlank();
        }
    }

    public boolean production() {
        return "production".equalsIgnoreCase(environment) || "prod".equalsIgnoreCase(environment);
    }

    public Set<String> adminEmailSet() {
        boolean adminEmailsMissing = adminEmails == null || adminEmails.isBlank();
        if (adminEmailsMissing) {
            return Set.of();
        }
        return Arrays.stream(adminEmails.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    public String baseUrl() {
        boolean baseUrlMissing = publicBaseUrl == null || publicBaseUrl.isBlank();
        if (baseUrlMissing) {
            return "http://localhost:5174";
        }
        boolean trailingSlash = publicBaseUrl.endsWith("/");
        return trailingSlash ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1) : publicBaseUrl;
    }
}
