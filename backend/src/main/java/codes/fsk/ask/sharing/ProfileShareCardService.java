package codes.fsk.ask.sharing;

import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.profile.Profile;
import codes.fsk.ask.sharing.ProfileShareCardOptions.Selection;
import codes.fsk.ask.storage.StorageRegistry;
import codes.fsk.ask.storage.StorageService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.stereotype.Service;

@Service
public class ProfileShareCardService {

    private static final int MAX_ENTRIES = 48;
    private static final int MAX_AVATAR_BYTES = 5 * 1024 * 1024;
    private static final int MAX_AVATAR_SIDE = 4096;

    private final AppProperties properties;
    private final ProfileShareCardRenderer renderer;
    private final StorageRegistry storage;
    private final Semaphore renders = new Semaphore(2, true);
    private final Map<String, byte[]> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > MAX_ENTRIES;
        }
    };

    public ProfileShareCardService(AppProperties properties, ProfileShareCardRenderer renderer, StorageRegistry storage) {
        this.properties = properties;
        this.renderer = renderer;
        this.storage = storage;
    }

    public record Card(byte[] png, String etag) {}

    public String fingerprint(Profile profile) {
        String raw = ProfileShareCardOptions.DESIGN_VERSION
                + "|" + profile.getUsername()
                + "|" + profile.getDisplayName()
                + "|" + profile.getVersion()
                + "|" + profile.getUpdatedAt()
                + "|" + profile.getAvatarVersion()
                + "|" + profile.getAvatarObjectKey()
                + "|" + publicBase();
        return CryptoUtils.sha256(raw).substring(0, 16);
    }

    public String etag(Profile profile, Selection selection) {
        return "\"" + fingerprint(profile) + "-" + selection.theme().id() + "-" + selection.title().id() + "\"";
    }

    public Card card(Profile profile, Selection selection) {
        String key = etag(profile, selection);
        synchronized (cache) {
            byte[] cached = cache.get(key);
            if (cached != null) {
                return new Card(cached, key);
            }
        }
        boolean acquired = false;
        try {
            acquired = renders.tryAcquire(8, TimeUnit.SECONDS);
            if (!acquired) {
                throw new IllegalStateException("Paylaşım kartı şu anda oluşturulamadı.");
            }
            synchronized (cache) {
                byte[] cached = cache.get(key);
                if (cached != null) {
                    return new Card(cached, key);
                }
            }
            BufferedImage avatar = loadAvatar(profile);
            String address = publicBase() + "/" + profile.getUsername();
            byte[] png = renderer.render(profile.getUsername(), profile.getDisplayName(), address, avatar, selection);
            synchronized (cache) {
                cache.put(key, png);
            }
            return new Card(png, key);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Paylaşım kartı oluşturulamadı.", ex);
        } finally {
            if (acquired) {
                renders.release();
            }
        }
    }

    public String conversationFingerprint(Profile profile, String conversationId, String question, String answer, String revision) {
        String raw = ProfileShareCardOptions.DESIGN_VERSION
                + "|conversation|" + conversationId
                + "|" + fingerprint(profile)
                + "|" + question
                + "|" + answer
                + "|" + revision;
        return CryptoUtils.sha256(raw).substring(0, 16);
    }

    public String conversationEtag(Profile profile, String conversationId, String question, String answer, String revision,
                                   ProfileShareCardOptions.Theme theme) {
        return "\"" + conversationFingerprint(profile, conversationId, question, answer, revision) + "-" + theme.id() + "\"";
    }

    public Card conversationCard(Profile profile, String conversationId, String question, String answer, String revision,
                                 ProfileShareCardOptions.Theme theme) {
        String key = conversationEtag(profile, conversationId, question, answer, revision, theme);
        synchronized (cache) {
            byte[] cached = cache.get(key);
            if (cached != null) {
                return new Card(cached, key);
            }
        }
        boolean acquired = false;
        try {
            acquired = renders.tryAcquire(8, TimeUnit.SECONDS);
            if (!acquired) {
                throw new IllegalStateException("Paylaşım kartı şu anda oluşturulamadı.");
            }
            synchronized (cache) {
                byte[] cached = cache.get(key);
                if (cached != null) {
                    return new Card(cached, key);
                }
            }
            BufferedImage avatar = loadAvatar(profile);
            String address = publicBase() + "/" + profile.getUsername() + "/c/" + conversationId;
            byte[] png = renderer.renderConversation(profile.getUsername(), profile.getDisplayName(), address,
                    question, answer, avatar, theme);
            synchronized (cache) {
                cache.put(key, png);
            }
            return new Card(png, key);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Paylaşım kartı oluşturulamadı.", ex);
        } finally {
            if (acquired) {
                renders.release();
            }
        }
    }

    public String publicBase() {
        String base = properties.baseUrl();
        if (base.startsWith("http://") && !base.contains("localhost") && !base.contains("127.0.0.1")) {
            return "https://" + base.substring("http://".length());
        }
        return base;
    }

    public String imageUrl(Profile profile, Selection selection) {
        return publicBase() + "/api/og/profiles/" + profile.getUsername() + ".png?"
                + selection.query() + "&v=" + fingerprint(profile);
    }

    public String shareUrl(Profile profile, Selection selection) {
        return publicBase() + "/" + profile.getUsername() + "?" + selection.query();
    }

    private BufferedImage loadAvatar(Profile profile) {
        if (profile.getAvatarObjectKey() == null || profile.getAvatarStorage() == null) {
            return null;
        }
        try (StorageService.StoredObject object = storage.forType(profile.getAvatarStorage())
                .download(profile.getAvatarObjectKey())) {
            if (object.contentLength() > MAX_AVATAR_BYTES) {
                return null;
            }
            byte[] bytes = readLimited(object.content());
            if (bytes == null) {
                return null;
            }
            try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                if (input == null) {
                    return null;
                }
                Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext()) {
                    return null;
                }
                ImageReader reader = readers.next();
                try {
                    reader.setInput(input, true, true);
                    int width = reader.getWidth(0);
                    int height = reader.getHeight(0);
                    if (width <= 0 || height <= 0 || width > MAX_AVATAR_SIDE || height > MAX_AVATAR_SIDE) {
                        return null;
                    }
                    return reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
        } catch (Exception ex) {
            return null;
        }
    }

    private byte[] readLimited(InputStream input) throws java.io.IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) >= 0) {
            total += read;
            if (total > MAX_AVATAR_BYTES) {
                return null;
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    int cacheSize() {
        synchronized (cache) {
            return cache.size();
        }
    }
}
