package codes.fsk.ask.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

public class FileSystemStorageService implements StorageService {

    private final Path root;
    private final Path legacyRoot;
    private final String type;

    public FileSystemStorageService(Path root, Path legacyRoot, String type) {
        this.root = root.toAbsolutePath().normalize();
        this.legacyRoot = legacyRoot.toAbsolutePath().normalize();
        this.type = type;
    }

    @Override
    public String type() {
        return type;
    }

    @Override
    public void upload(String key, byte[] content, String contentType) {
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Path temporary = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() + ".tmp");
            Files.write(temporary, content);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            throw new StorageException("Dosya kaydedilemedi.", false, ex);
        }
    }

    @Override
    public StoredObject download(String key) {
        Path file = resolve(key);
        if (!Files.isRegularFile(file)) {
            throw new StorageException("Dosya bulunamadı.", true, null);
        }
        try {
            String contentType = contentType(key);
            InputStream content = Files.newInputStream(file);
            long length = Files.size(file);
            return new StoredObject(content, length, contentType, null);
        } catch (IOException ex) {
            throw new StorageException("Dosya okunamadı.", false, ex);
        }
    }

    @Override
    public void delete(String key) {
        Path file = resolve(key);
        try {
            Files.deleteIfExists(file);
        } catch (IOException ex) {
            throw new StorageException("Dosya silinemedi.", false, ex);
        }
    }

    @Override
    public void copy(String sourceKey, String targetKey) {
        Path source = resolve(sourceKey);
        Path target = resolve(targetKey);
        if (!Files.isRegularFile(source)) {
            throw new StorageException("Kaynak dosya bulunamadı.", true, null);
        }
        try {
            Files.createDirectories(target.getParent());
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            throw new StorageException("Dosya kopyalanamadı.", false, ex);
        }
    }

    @Override
    public ObjectMetadata metadata(String key) {
        Path file = resolve(key);
        if (!Files.isRegularFile(file)) {
            throw new StorageException("Dosya bulunamadı.", true, null);
        }
        try {
            Instant modified = Files.getLastModifiedTime(file).toInstant();
            return new ObjectMetadata(Files.size(file), contentType(key), null, modified);
        } catch (IOException ex) {
            throw new StorageException("Dosya bilgisi okunamadı.", false, ex);
        }
    }

    private Path resolve(String key) {
        boolean legacy = "legacy".equals(type);
        if (legacy) {
            if (!StorageKeys.validLegacyKey(key)) {
                throw new StorageException("Geçersiz dosya anahtarı.", false, null);
            }
            Path file = legacyRoot.resolve(key).normalize();
            if (!file.startsWith(legacyRoot)) {
                throw new StorageException("Geçersiz dosya anahtarı.", false, null);
            }
            return file;
        }
        if (!StorageKeys.validAvatarKey(key)) {
            throw new StorageException("Geçersiz dosya anahtarı.", false, null);
        }
        Path file = root.resolve(key).normalize();
        if (!file.startsWith(root)) {
            throw new StorageException("Geçersiz dosya anahtarı.", false, null);
        }
        return file;
    }

    private static String contentType(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".gif")) {
            return "image/gif";
        }
        return "image/png";
    }
}
