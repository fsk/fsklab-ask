package codes.fsk.ask.sharing;

import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.conversation.Conversation;
import codes.fsk.ask.conversation.ConversationRepository;
import codes.fsk.ask.conversation.Message;
import codes.fsk.ask.conversation.MessageRepository;
import codes.fsk.ask.profile.Profile;
import codes.fsk.ask.profile.ProfileRepository;
import codes.fsk.ask.profile.UsernamePolicy;
import codes.fsk.ask.storage.StorageRegistry;
import codes.fsk.ask.storage.StorageService;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import codes.fsk.ask.sharing.OgImageRenderer.Line;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class OpenGraphService {

    private static final Pattern PROFILE = Pattern.compile("^/([A-Za-z0-9_]{1,30})/?$");
    private static final Pattern CONVERSATION = Pattern.compile("^/([A-Za-z0-9_]{1,30})/c/([0-9a-fA-F-]{36})/?$");
    private static final String DEFAULT_TITLE = "Ask · Anonim soru ve cevap";
    private static final String DEFAULT_DESCRIPTION = "Sana söyleyemediklerini anonim olarak söylesinler.";

    private final AppProperties properties;
    private final ProfileRepository profiles;
    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final OgImageRenderer renderer;
    private final StorageRegistry storage;

    public byte[] defaultImage() {
        String url = displayUrl(properties.baseUrl());
        return renderer.render("Anonim soru ve cevap", DEFAULT_DESCRIPTION, "ask.fsk.codes", url, List.of());
    }

    public byte[] profileImage(String username) {
        Profile profile = findProfile(username);
        if (profile == null) {
            return null;
        }
        String prompt = profile.getQuestionPrompt();
        String title = "@" + profile.getUsername();
        String handle = profile.getDisplayName() + " · @" + profile.getUsername();
        String profileAddress = properties.baseUrl() + "/" + profile.getUsername();
        String url = displayUrl(profileAddress);
        BufferedImage avatar = loadAvatar(profile);
        return renderer.render(title, prompt, handle, url, List.of(), avatar);
    }

    private BufferedImage loadAvatar(Profile profile) {
        if (profile.getAvatarObjectKey() == null || profile.getAvatarStorage() == null) {
            return null;
        }
        try (StorageService.StoredObject object = storage.forType(profile.getAvatarStorage())
                .download(profile.getAvatarObjectKey())) {
            return ImageIO.read(object.content());
        } catch (Exception ex) {
            return null;
        }
    }

    public byte[] conversationImage(UUID id) {
        Conversation conversation = conversations.findById(id).orElse(null);
        boolean unavailable = conversation == null || !conversation.isPublished();
        if (unavailable) {
            return null;
        }
        Profile profile = profiles.findById(conversation.getProfileId()).orElse(null);
        if (profile == null) {
            return null;
        }
        List<Line> lines = new ArrayList<>();
        for (Message message : messages.findByConversationIdOrderByPositionAsc(id)) {
            if (message.isApproved()) {
                boolean ownerMessage = Message.OWNER.equals(message.getSenderType());
                String senderName = ownerMessage ? profile.getDisplayName() : "Anonim";
                lines.add(new Line(senderName, message.getContent()));
            }
        }
        String title = "@" + profile.getUsername();
        String profileAddress = properties.baseUrl() + "/" + profile.getUsername();
        String url = displayUrl(profileAddress);
        BufferedImage avatar = loadAvatar(profile);
        return renderer.render(title, profile.getDisplayName(), "", url, lines, avatar);
    }

    public String renderIndex(String path) {
        String html = loadIndex();
        Meta meta = metaFor(path);
        String robots = meta.indexable() ? "" : "<meta name=\"robots\" content=\"noindex\" />";
        String escapedTitle = escape(meta.title());
        String escapedDescription = escape(meta.description());
        String escapedUrl = escape(meta.url());
        String escapedImage = escape(meta.image());
        String tags = """
                <title>%s</title>
                <meta name="description" content="%s" />
                <meta property="og:type" content="%s" />
                <meta property="og:site_name" content="Ask" />
                <meta property="og:locale" content="tr_TR" />
                <meta property="og:title" content="%s" />
                <meta property="og:description" content="%s" />
                <meta property="og:url" content="%s" />
                <meta property="og:image" content="%s" />
                <meta property="og:image:width" content="1200" />
                <meta property="og:image:height" content="630" />
                <meta name="twitter:card" content="summary_large_image" />
                <meta name="twitter:title" content="%s" />
                <meta name="twitter:description" content="%s" />
                <meta name="twitter:image" content="%s" />
                <link rel="canonical" href="%s" />
                %s
                """.formatted(
                escapedTitle, escapedDescription, meta.type(),
                escapedTitle, escapedDescription, escapedUrl, escapedImage,
                escapedTitle, escapedDescription, escapedImage, escapedUrl,
                robots);

        html = html.replaceAll("(?is)<title>.*?</title>", "");
        html = html.replaceAll("(?is)<meta\\s+name=\"description\"[^>]*>", "");
        return html.replace("</head>", tags + "</head>");
    }

    private record Meta(String title, String description, String url, String image, String type, boolean indexable) {}

    private Meta metaFor(String path) {
        String base = properties.baseUrl();
        Matcher conversationMatcher = CONVERSATION.matcher(path);
        if (conversationMatcher.matches()) {
            return conversationMeta(path, base, conversationMatcher);
        }

        Matcher profileMatcher = PROFILE.matcher(path);
        boolean profileRoute = profileMatcher.matches() && !UsernamePolicy.reserved(profileMatcher.group(1));
        if (profileRoute) {
            String username = profileMatcher.group(1);
            Profile profile = findProfile(username);
            if (profile != null) {
                boolean biographyMissing = profile.getBiography() == null || profile.getBiography().isBlank();
                String bio = biographyMissing ? profile.getQuestionPrompt() : profile.getBiography();
                String title = profile.getDisplayName() + " (@" + profile.getUsername() + ") · Ask";
                String description = shorten(bio, 180) + " · Anonim mesaj gönder.";
                String url = base + "/" + profile.getUsername();
                String image = base + "/api/og/profiles/" + profile.getUsername() + ".png";
                return new Meta(title, description, url, image, "profile", true);
            }
        }

        boolean privateRoute = path.startsWith("/panel") || path.startsWith("/gelen-kutum")
                || path.startsWith("/moderasyon") || path.startsWith("/baslangic");
        boolean rootPath = path.equals("/");
        String canonicalPath = rootPath ? "/" : path;
        String url = base + canonicalPath;
        String image = base + "/api/og/default.png";
        boolean indexable = !privateRoute;
        return new Meta(DEFAULT_TITLE, DEFAULT_DESCRIPTION, url, image, "website", indexable);
    }

    private Meta conversationMeta(String path, String base, Matcher conversationMatcher) {
        String username = conversationMatcher.group(1);
        Profile profile = findProfile(username);
        String conversationId = conversationMatcher.group(2);
        UUID id = parseUuid(conversationId);
        boolean targetKnown = profile != null && id != null;
        if (targetKnown) {
            Conversation conversation = conversations.findById(id).orElse(null);
            boolean publishedForProfile = conversation != null
                    && conversation.isPublished()
                    && conversation.getProfileId().equals(profile.getId());
            if (publishedForProfile) {
                List<Message> approved = messages.findByConversationIdOrderByPositionAsc(id).stream()
                        .filter(Message::isApproved).toList();
                String question = approved.stream().filter(Message::isAnonymous).map(Message::getContent)
                        .findFirst().orElse("");
                String answer = approved.stream().filter(m -> Message.OWNER.equals(m.getSenderType()))
                        .map(Message::getContent).findFirst().orElse(null);
                boolean unanswered = answer == null;
                String description = unanswered
                        ? "Anonim: " + shorten(question, 180)
                        : "Anonim: " + shorten(question, 110) + " — " + profile.getDisplayName() + ": "
                        + shorten(answer, 110);
                String title = profile.getDisplayName() + " anonim bir mesajı yanıtladı · Ask";
                String url = base + "/" + profile.getUsername() + "/c/" + id;
                String image = base + "/api/og/conversations/" + id + ".png";
                return new Meta(title, description, url, image, "article", true);
            }
        }
        String url = base + path;
        String image = base + "/api/og/default.png";
        return new Meta(DEFAULT_TITLE, DEFAULT_DESCRIPTION, url, image, "website", false);
    }

    private UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private Profile findProfile(String username) {
        boolean invalidUsername = username == null
                || !UsernamePolicy.validFormat(username)
                || UsernamePolicy.reserved(username);
        if (invalidUsername) {
            return null;
        }
        String normalized = UsernamePolicy.normalize(username);
        return profiles.findByUsernameNormalized(normalized).orElse(null);
    }

    private String loadIndex() {
        String dir = properties.frontendDir();
        boolean directoryConfigured = dir != null && !dir.isBlank();
        if (directoryConfigured) {
            Path index = Path.of(dir, "index.html");
            if (Files.isRegularFile(index)) {
                try {
                    return Files.readString(index, StandardCharsets.UTF_8);
                } catch (Exception ignored) {
                    // Use fallback document.
                }
            }
        }
        return """
                <!doctype html>
                <html lang="tr">
                <head><meta charset="UTF-8" /><meta name="viewport" content="width=device-width, initial-scale=1" /></head>
                <body><div id="root"></div></body>
                </html>
                """;
    }

    static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private static String shorten(String value, int max) {
        String text = value == null ? "" : value.replaceAll("\\s+", " ").trim();
        if (text.length() <= max) {
            return text;
        }
        return text.substring(0, max - 1).trim() + "…";
    }

    private static String displayUrl(String url) {
        return url.replaceFirst("^https?://", "");
    }
}
