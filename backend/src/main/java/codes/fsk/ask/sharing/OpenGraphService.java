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
import codes.fsk.ask.sharing.ProfileShareCardOptions.Selection;
import codes.fsk.ask.user.UserAccount;
import codes.fsk.ask.user.UserRepository;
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
    private final ProfileShareCardService cards;
    private final StorageRegistry storage;
    private final UserRepository users;

    public byte[] defaultImage() {
        String url = displayUrl(properties.baseUrl());
        return renderer.render("Anonim soru ve cevap", DEFAULT_DESCRIPTION, "ask.fsk.codes", url, List.of());
    }

    public byte[] profileImage(String username) {
        ProfileShareCardService.Card card = profileCard(username, null, null);
        return card == null ? null : card.png();
    }

    public ProfileShareCardService.Card profileCard(String username, String theme, String title) {
        Profile profile = findProfile(username);
        if (profile == null) {
            return null;
        }
        return cards.card(profile, ProfileShareCardOptions.parse(theme, title));
    }

    public Profile publicProfile(String username) {
        return findProfile(username);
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
        ProfileShareCardService.Card card = conversationCard(id, null);
        return card == null ? null : card.png();
    }

    public ProfileShareCardService.Card conversationCard(UUID id, String theme) {
        ConversationContent content = publicConversation(id);
        if (content == null) {
            return null;
        }
        return cards.conversationCard(content.profile(), id.toString(), content.question(), content.answer(),
                content.revision(), ProfileShareCardOptions.Theme.parse(theme));
    }

    private record ConversationContent(Profile profile, String question, String answer, String revision) {}

    private ConversationContent publicConversation(UUID id) {
        Conversation conversation = conversations.findById(id).orElse(null);
        if (conversation == null || !conversation.isPublished()) {
            return null;
        }
        Profile profile = profiles.findById(conversation.getProfileId()).orElse(null);
        if (profile == null) {
            return null;
        }
        UserAccount user = users.findById(profile.getUserId()).orElse(null);
        if (user == null || user.isDeleted()) {
            return null;
        }
        Message question = null;
        Message answer = null;
        for (Message message : messages.findByConversationIdOrderByPositionAsc(id)) {
            if (!message.isApproved()) {
                continue;
            }
            if (question == null && message.isAnonymous()) {
                question = message;
            }
            if (answer == null && Message.OWNER.equals(message.getSenderType())) {
                answer = message;
            }
        }
        if (question == null) {
            return null;
        }
        String answerText = answer == null ? "" : answer.getContent();
        String revision = question.getModerationRevision() + ":" + (answer == null ? "" : answer.getModerationRevision())
                + ":" + conversation.getUpdatedAt();
        return new ConversationContent(profile, question.getContent(), answerText, revision);
    }

    public String renderIndex(String path) {
        return renderIndex(path, null, null);
    }

    public String renderIndex(String path, String theme, String title) {
        String html = loadIndex();
        Meta meta = metaFor(path, theme, title);
        String robots = meta.indexable() ? "" : "<meta name=\"robots\" content=\"noindex\" />";
        String escapedTitle = escape(meta.title());
        String escapedDescription = escape(meta.description());
        String escapedUrl = escape(meta.url());
        String escapedImage = escape(meta.image());
        String escapedAlt = escape(meta.imageAlt());
        String escapedCanonical = escape(meta.canonical());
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
                <meta property="og:image:secure_url" content="%s" />
                <meta property="og:image:width" content="1200" />
                <meta property="og:image:height" content="630" />
                <meta property="og:image:type" content="image/png" />
                <meta property="og:image:alt" content="%s" />
                <meta name="twitter:card" content="summary_large_image" />
                <meta name="twitter:title" content="%s" />
                <meta name="twitter:description" content="%s" />
                <meta name="twitter:image" content="%s" />
                <meta name="twitter:image:alt" content="%s" />
                <link rel="canonical" href="%s" />
                %s
                """.formatted(
                escapedTitle, escapedDescription, meta.type(),
                escapedTitle, escapedDescription, escapedUrl, escapedImage, escapedImage,
                escapedAlt,
                escapedTitle, escapedDescription, escapedImage, escapedAlt, escapedCanonical,
                robots);

        html = html.replaceAll("(?is)<title>.*?</title>", "");
        html = html.replaceAll("(?is)<meta\\s+(?:name|property)=\"(?:description|og:[^\"]+|twitter:[^\"]+)\"[^>]*>", "");
        html = html.replaceAll("(?is)<link\\s+rel=\"canonical\"[^>]*>", "");
        return html.replace("</head>", Matcher.quoteReplacement(tags + "</head>"));
    }

    private record Meta(String title, String description, String url, String image, String imageAlt, String canonical,
                        String type, boolean indexable) {}

    private Meta metaFor(String path, String theme, String title) {
        String base = cards.publicBase();
        Matcher conversationMatcher = CONVERSATION.matcher(path);
        if (conversationMatcher.matches()) {
            return conversationMeta(path, base, conversationMatcher, theme);
        }

        Matcher profileMatcher = PROFILE.matcher(path);
        boolean profileRoute = profileMatcher.matches() && !UsernamePolicy.reserved(profileMatcher.group(1));
        if (profileRoute) {
            String username = profileMatcher.group(1);
            Profile profile = findProfile(username);
            if (profile != null) {
                Selection selection = ProfileShareCardOptions.parse(theme, title);
                boolean biographyMissing = profile.getBiography() == null || profile.getBiography().isBlank();
                String bio = biographyMissing ? profile.getQuestionPrompt() : profile.getBiography();
                String metaTitle = selection.title().text() + " · @" + profile.getUsername();
                String description = shorten(bio, 180) + " · Anonim mesaj gönder.";
                String canonical = base + "/" + profile.getUsername();
                boolean customized = theme != null || title != null;
                String url = customized ? cards.shareUrl(profile, selection) : canonical;
                String image = cards.imageUrl(profile, selection);
                String alt = "@" + profile.getUsername() + " için ask.fsk.codes paylaşım kartı: " + selection.title().text();
                return new Meta(metaTitle, description, url, image, alt, canonical, "profile", true);
            }
        }

        boolean privateRoute = path.startsWith("/panel") || path.startsWith("/gelen-kutum")
                || path.startsWith("/moderasyon") || path.startsWith("/baslangic");
        boolean rootPath = path.equals("/");
        String canonicalPath = rootPath ? "/" : path;
        String url = base + canonicalPath;
        String image = base + "/api/og/default.png";
        boolean indexable = !privateRoute;
        return new Meta(DEFAULT_TITLE, DEFAULT_DESCRIPTION, url, image, DEFAULT_TITLE, url, "website", indexable);
    }

    private Meta conversationMeta(String path, String base, Matcher conversationMatcher, String theme) {
        String username = conversationMatcher.group(1);
        Profile profile = findProfile(username);
        String conversationId = conversationMatcher.group(2);
        UUID id = parseUuid(conversationId);
        boolean targetKnown = profile != null && id != null;
        if (targetKnown) {
            ConversationContent content = publicConversation(id);
            boolean publishedForProfile = content != null && content.profile().getId().equals(profile.getId());
            if (publishedForProfile) {
                ProfileShareCardOptions.Theme selected = ProfileShareCardOptions.Theme.parse(theme);
                boolean unanswered = content.answer().isBlank();
                String description = unanswered
                        ? "Anonim: " + shorten(content.question(), 180)
                        : "Anonim: " + shorten(content.question(), 110) + " — " + profile.getDisplayName() + ": "
                        + shorten(content.answer(), 110);
                String title = unanswered
                        ? "@" + profile.getUsername() + " anonim bir soru aldı · Ask"
                        : "Anonim bir soruyu cevapladım. · @" + profile.getUsername();
                String canonical = base + "/" + profile.getUsername() + "/c/" + id;
                String url = theme == null ? canonical : canonical + "?theme=" + selected.id();
                String image = base + "/api/og/conversations/" + id + ".png?theme=" + selected.id()
                        + "&v=" + cards.conversationFingerprint(profile, id.toString(), content.question(), content.answer(), content.revision());
                String alt = "@" + profile.getUsername() + " için soru ve cevap paylaşım kartı";
                return new Meta(title, description, url, image, alt, canonical, "article", true);
            }
        }
        String url = base + path;
        String image = base + "/api/og/default.png";
        return new Meta(DEFAULT_TITLE, DEFAULT_DESCRIPTION, url, image, DEFAULT_TITLE, url, "website", false);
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
        Profile profile = profiles.findByUsernameNormalized(normalized).orElse(null);
        if (profile == null) {
            return null;
        }
        UserAccount user = users.findById(profile.getUserId()).orElse(null);
        if (user == null || user.isDeleted()) {
            return null;
        }
        return profile;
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
