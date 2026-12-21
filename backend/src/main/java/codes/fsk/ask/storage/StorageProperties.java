package codes.fsk.ask.storage;

import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(
        String type,
        String bucket,
        String accountId,
        String accessKeyId,
        String secretAccessKey,
        String endpoint,
        String region
) {
    public String normalizedType() {
        if (type == null || type.isBlank()) {
            return "filesystem";
        }
        return type.trim().toLowerCase(Locale.ROOT);
    }
}
