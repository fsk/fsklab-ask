package codes.fsk.ask.profile;

import codes.fsk.ask.common.ApiException;
import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class AvatarImageProcessor {

    public static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final int MAX_OUTPUT = 512;
    private static final int MAX_DIMENSION = 8000;
    private static final long MAX_PIXELS = 25_000_000L;
    private static final int MIN_DIMENSION = 16;

    public byte[] process(MultipartFile file) {
        boolean missing = file == null || file.isEmpty();
        if (missing) {
            throw ApiException.badRequest("INVALID_IMAGE", "Bir görsel seçmelisin.");
        }
        if (file.getSize() > MAX_BYTES) {
            throw ApiException.badRequest("FILE_TOO_LARGE", "Profil fotoğrafı en fazla 5 MB olabilir.");
        }
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length > MAX_BYTES) {
                throw ApiException.badRequest("FILE_TOO_LARGE", "Profil fotoğrafı en fazla 5 MB olabilir.");
            }
            return process(bytes);
        } catch (IOException ex) {
            throw ApiException.badRequest("INVALID_IMAGE", "Görsel işlenemedi.");
        }
    }

    public byte[] process(byte[] bytes) {
        String format = detectFormat(bytes);
        if (format == null) {
            throw ApiException.badRequest("INVALID_IMAGE", "Yalnızca JPEG, PNG veya WebP görseller yüklenebilir.");
        }
        if (animatedWebp(bytes)) {
            throw ApiException.badRequest("INVALID_IMAGE", "Hareketli WebP görseller desteklenmiyor.");
        }
        BufferedImage decoded = decode(bytes);
        int orientation = orientation(bytes);
        BufferedImage oriented = applyOrientation(decoded, orientation);
        BufferedImage resized = resize(oriented);
        return encodeWebp(resized);
    }

    static String detectFormat(byte[] bytes) {
        if (bytes.length < 12) {
            return null;
        }
        boolean jpeg = (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
        if (jpeg) {
            return "jpeg";
        }
        boolean png = (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G'
                && (bytes[4] & 0xFF) == 0x0D && (bytes[5] & 0xFF) == 0x0A
                && (bytes[6] & 0xFF) == 0x1A && (bytes[7] & 0xFF) == 0x0A;
        if (png) {
            return "png";
        }
        boolean webp = bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
        if (webp) {
            return "webp";
        }
        return null;
    }

    private static boolean animatedWebp(byte[] bytes) {
        if (!"webp".equals(detectFormat(bytes))) {
            return false;
        }
        int offset = 12;
        while (offset + 8 <= bytes.length) {
            String chunk = new String(bytes, offset, 4, StandardCharsets.US_ASCII);
            if ("ANIM".equals(chunk) || "ANMF".equals(chunk)) {
                return true;
            }
            int size = (bytes[offset + 4] & 0xFF)
                    | ((bytes[offset + 5] & 0xFF) << 8)
                    | ((bytes[offset + 6] & 0xFF) << 16)
                    | ((bytes[offset + 7] & 0xFF) << 24);
            if (size < 0) {
                return false;
            }
            offset += 8 + size + (size & 1);
        }
        return false;
    }

    private static BufferedImage decode(byte[] bytes) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw ApiException.badRequest("INVALID_IMAGE", "Görsel okunamadı veya bozuk.");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                boolean tooLarge = width > MAX_DIMENSION || height > MAX_DIMENSION
                        || (long) width * height > MAX_PIXELS;
                if (tooLarge) {
                    throw ApiException.badRequest("INVALID_IMAGE", "Görsel boyutları çok büyük.");
                }
                boolean tooSmall = width < MIN_DIMENSION || height < MIN_DIMENSION;
                if (tooSmall) {
                    throw ApiException.badRequest("INVALID_IMAGE", "Görsel boyutları çok küçük.");
                }
                BufferedImage image = reader.read(0);
                if (image == null) {
                    throw ApiException.badRequest("INVALID_IMAGE", "Görsel okunamadı veya bozuk.");
                }
                return image;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException ex) {
            if (ex instanceof ApiException apiException) {
                throw apiException;
            }
            throw ApiException.badRequest("INVALID_IMAGE", "Görsel okunamadı veya bozuk.");
        }
    }

    private static int orientation(byte[] bytes) {
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
            ExifIFD0Directory directory = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
            if (directory != null && directory.containsTag(ExifIFD0Directory.TAG_ORIENTATION)) {
                return directory.getInt(ExifIFD0Directory.TAG_ORIENTATION);
            }
            for (var candidate : metadata.getDirectories()) {
                if (candidate.containsTag(ExifIFD0Directory.TAG_ORIENTATION)) {
                    return candidate.getInt(ExifIFD0Directory.TAG_ORIENTATION);
                }
            }
        } catch (Exception ignored) {
            // Yön bilgisi okunamazsa görsel olduğu gibi işlenir.
        }
        return 1;
    }

    static BufferedImage applyOrientation(BufferedImage source, int orientation) {
        int width = source.getWidth();
        int height = source.getHeight();
        AffineTransform transform = new AffineTransform();
        int targetWidth = width;
        int targetHeight = height;
        switch (orientation) {
            case 2 -> {
                transform.scale(-1, 1);
                transform.translate(-width, 0);
            }
            case 3 -> {
                transform.translate(width, height);
                transform.rotate(Math.PI);
            }
            case 4 -> {
                transform.scale(1, -1);
                transform.translate(0, -height);
            }
            case 5 -> {
                transform.rotate(Math.PI / 2);
                transform.scale(1, -1);
                targetWidth = height;
                targetHeight = width;
            }
            case 6 -> {
                transform.translate(height, 0);
                transform.rotate(Math.PI / 2);
                targetWidth = height;
                targetHeight = width;
            }
            case 7 -> {
                transform.scale(-1, 1);
                transform.translate(-height, 0);
                transform.translate(0, width);
                transform.rotate(3 * Math.PI / 2);
                targetWidth = height;
                targetHeight = width;
            }
            case 8 -> {
                transform.translate(0, width);
                transform.rotate(3 * Math.PI / 2);
                targetWidth = height;
                targetHeight = width;
            }
            default -> {
                return source;
            }
        }
        BufferedImage output = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = output.createGraphics();
        graphics.drawImage(source, transform, null);
        graphics.dispose();
        return output;
    }

    private static BufferedImage resize(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        double scale = Math.min(1.0, Math.min((double) MAX_OUTPUT / width, (double) MAX_OUTPUT / height));
        int targetWidth = Math.max(1, (int) Math.round(width * scale));
        int targetHeight = Math.max(1, (int) Math.round(height * scale));
        BufferedImage output = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = output.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.drawImage(source, 0, 0, targetWidth, targetHeight, null);
        graphics.dispose();
        return output;
    }

    private static byte[] encodeWebp(BufferedImage image) {
        if (!ImageIO.getImageWritersByFormatName("webp").hasNext()) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "IMAGE_PROCESSING_UNAVAILABLE", "Görsel dönüştürme şu anda kullanılamıyor.");
        }
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            boolean written = ImageIO.write(image, "webp", output);
            if (!written || output.size() == 0) {
                throw ApiException.badRequest("INVALID_IMAGE", "Görsel dönüştürülemedi.");
            }
            return output.toByteArray();
        } catch (IOException ex) {
            throw ApiException.badRequest("INVALID_IMAGE", "Görsel dönüştürülemedi.");
        }
    }
}
