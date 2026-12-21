package codes.fsk.ask.storage;

import codes.fsk.ask.config.AppProperties;
import jakarta.annotation.PreDestroy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class StorageRegistry {

    private final StorageService active;
    private final FileSystemStorageService filesystem;
    private final FileSystemStorageService legacy;

    public StorageRegistry(StorageProperties properties, AppProperties appProperties) {
        String type = properties.normalizedType();
        Path uploadRoot = Path.of(appProperties.uploadDir());
        this.filesystem = new FileSystemStorageService(uploadRoot, uploadRoot.resolve("avatars"), "filesystem");
        this.legacy = new FileSystemStorageService(uploadRoot, uploadRoot.resolve("avatars"), "legacy");
        if ("filesystem".equals(type)) {
            this.active = filesystem;
            return;
        }
        if ("r2".equals(type)) {
            List<String> missing = missingR2Configuration(properties);
            if (!missing.isEmpty()) {
                throw new IllegalStateException("R2 depolama etkin ancak zorunlu yapılandırma eksik: "
                        + String.join(", ", missing));
            }
            this.active = new R2StorageService(properties);
            return;
        }
        throw new IllegalStateException("Desteklenmeyen STORAGE_TYPE değeri: " + type
                + ". Beklenen değerler: filesystem, r2.");
    }

    public StorageService active() {
        return active;
    }

    public StorageService forType(String type) {
        if ("legacy".equals(type)) {
            return legacy;
        }
        if ("filesystem".equals(type)) {
            return filesystem;
        }
        if ("r2".equals(type) && active instanceof R2StorageService) {
            return active;
        }
        throw new StorageException("Bu depolama türü kullanılamıyor: " + type, false, null);
    }

    static List<String> missingR2Configuration(StorageProperties properties) {
        List<String> missing = new ArrayList<>();
        if (blank(properties.bucket())) {
            missing.add("R2_BUCKET_NAME");
        }
        boolean endpointMissing = blank(properties.endpoint());
        if (endpointMissing && blank(properties.accountId())) {
            missing.add("R2_ACCOUNT_ID");
        }
        if (blank(properties.accessKeyId())) {
            missing.add("R2_ACCESS_KEY_ID");
        }
        if (blank(properties.secretAccessKey())) {
            missing.add("R2_SECRET_ACCESS_KEY");
        }
        return missing;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    @PreDestroy
    public void close() {
        if (active instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception ignored) {
                // Kapanış sırasında oluşan hata uygulama durdurmayı etkilemez.
            }
        }
    }
}
