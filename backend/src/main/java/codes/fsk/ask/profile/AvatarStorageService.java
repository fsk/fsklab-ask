package codes.fsk.ask.profile;

import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.config.AppProperties;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AvatarStorageService {

    private static final long MAX_BYTES = 2L * 1024 * 1024;
    private static final int SIZE = 512;

    private final Path directory;

    public AvatarStorageService(AppProperties properties) {
        this.directory = Path.of(properties.uploadDir(), "avatars").toAbsolutePath().normalize();
    }

    public String store(UUID profileId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("INVALID_IMAGE", "Bir görsel seçmelisin.");
        }
        if (file.getSize() > MAX_BYTES) {
            throw ApiException.badRequest("FILE_TOO_LARGE", "Profil fotoğrafı en fazla 2 MB olabilir.");
        }
        try {
            byte[] bytes = file.getBytes();
            if (!isSupportedImage(bytes)) {
                throw ApiException.badRequest("INVALID_IMAGE", "Yalnızca PNG, JPEG veya GIF görseller yüklenebilir.");
            }
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
            if (source == null) {
                throw ApiException.badRequest("INVALID_IMAGE", "Görsel okunamadı.");
            }
            if (source.getWidth() > 8000 || source.getHeight() > 8000 || source.getWidth() < 16 || source.getHeight() < 16) {
                throw ApiException.badRequest("INVALID_IMAGE", "Görsel boyutları desteklenmiyor.");
            }
            BufferedImage square = cropAndResize(source);
            Files.createDirectories(directory);
            deleteExisting(profileId);
            String filename = profileId + "-" + UUID.randomUUID().toString().substring(0, 8) + ".png";
            Path target = directory.resolve(filename).normalize();
            if (!target.startsWith(directory)) {
                throw ApiException.badRequest("INVALID_IMAGE", "Geçersiz dosya.");
            }
            ImageIO.write(square, "png", target.toFile());
            return "/uploads/avatars/" + filename;
        } catch (IOException e) {
            throw ApiException.badRequest("INVALID_IMAGE", "Görsel işlenemedi.");
        }
    }

    public void delete(String avatarUrl) {
        if (avatarUrl == null || !avatarUrl.startsWith("/uploads/avatars/")) {
            return;
        }
        String filename = avatarUrl.substring("/uploads/avatars/".length());
        if (!filename.matches("[A-Za-z0-9._-]+")) {
            return;
        }
        try {
            Files.deleteIfExists(directory.resolve(filename));
        } catch (IOException ignored) {
            // Missing files do not block profile updates.
        }
    }

    private void deleteExisting(UUID profileId) throws IOException {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (var stream = Files.list(directory)) {
            stream.filter(path -> path.getFileName().toString().startsWith(profileId.toString() + "-"))
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                            // Best effort cleanup.
                        }
                    });
        }
    }

    public Path directory() {
        return directory;
    }

    private static boolean isSupportedImage(byte[] bytes) {
        if (bytes.length < 12) {
            return false;
        }
        boolean png = (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G';
        boolean jpeg = (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
        boolean gif = bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F';
        return png || jpeg || gif;
    }

    private static BufferedImage cropAndResize(BufferedImage source) {
        int side = Math.min(source.getWidth(), source.getHeight());
        int x = (source.getWidth() - side) / 2;
        int y = (source.getHeight() - side) / 2;
        int target = Math.min(SIZE, side);
        BufferedImage output = new BufferedImage(target, target, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = output.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(source, 0, 0, target, target, x, y, x + side, y + side, null);
        g.dispose();
        return output;
    }
}
