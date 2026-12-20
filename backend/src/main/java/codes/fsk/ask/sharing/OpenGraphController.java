package codes.fsk.ask.sharing;

import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.conversation.Conversation;
import codes.fsk.ask.conversation.ConversationRepository;
import codes.fsk.ask.conversation.Message;
import codes.fsk.ask.conversation.MessageRepository;
import codes.fsk.ask.profile.Profile;
import codes.fsk.ask.profile.ProfileRepository;
import codes.fsk.ask.profile.UsernamePolicy;
import codes.fsk.ask.sharing.OgImageRenderer.Line;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@Controller
public class OpenGraphController {

    private static final Pattern PROFILE = Pattern.compile("^/([A-Za-z0-9_]{3,30})/?$");
    private static final Pattern CONVERSATION = Pattern.compile("^/([A-Za-z0-9_]{3,30})/c/([0-9a-fA-F-]{36})/?$");
    private static final String DEFAULT_TITLE = "Ask · Anonim soru ve cevap";
    private static final String DEFAULT_DESCRIPTION = "Sana söyleyemediklerini anonim olarak söylesinler.";

    private final AppProperties properties;
    private final ProfileRepository profiles;
    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final OgImageRenderer renderer;

    public OpenGraphController(AppProperties properties, ProfileRepository profiles,
                               ConversationRepository conversations, MessageRepository messages,
                               OgImageRenderer renderer) {
        this.properties = properties;
        this.profiles = profiles;
        this.conversations = conversations;
        this.messages = messages;
        this.renderer = renderer;
    }

    @GetMapping("/api/og/default.png")
    public ResponseEntity<byte[]> defaultImage() {
        byte[] png = renderer.render("Anonim soru ve cevap", DEFAULT_DESCRIPTION, "ask.fsk.codes",
                displayUrl(properties.baseUrl()), List.of());
        return png(png);
    }

    @GetMapping("/api/og/profiles/{username}.png")
    public ResponseEntity<byte[]> profileImage(@PathVariable String username) {
        Profile profile = findProfile(username);
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }
        String prompt = profile.getQuestionPrompt();
        byte[] png = renderer.render("@" + profile.getUsername(), prompt,
                profile.getDisplayName() + " · @" + profile.getUsername(),
                displayUrl(properties.baseUrl() + "/" + profile.getUsername()), List.of());
        return png(png);
    }

    @GetMapping("/api/og/conversations/{id}.png")
    public ResponseEntity<byte[]> conversationImage(@PathVariable UUID id) {
        Conversation conversation = conversations.findById(id).orElse(null);
        if (conversation == null || !conversation.isPublished()) {
            return ResponseEntity.notFound().build();
        }
        Profile profile = profiles.findById(conversation.getProfileId()).orElse(null);
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }
        List<Line> lines = new ArrayList<>();
        for (Message message : messages.findByConversationIdOrderByPositionAsc(id)) {
            if (message.isApproved()) {
                lines.add(new Line(Message.OWNER.equals(message.getSenderType()) ? profile.getDisplayName() : "Anonim",
                        message.getContent()));
            }
        }
        byte[] png = renderer.render("@" + profile.getUsername(), profile.getDisplayName(), "",
                displayUrl(properties.baseUrl() + "/" + profile.getUsername()), lines);
        return png(png);
    }

    public String renderIndex(String path) {
        String html = loadIndex();
        Meta meta = metaFor(path);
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
                escape(meta.title()), escape(meta.description()), meta.type(),
                escape(meta.title()), escape(meta.description()), escape(meta.url()), escape(meta.image()),
                escape(meta.title()), escape(meta.description()), escape(meta.image()), escape(meta.url()),
                meta.indexable() ? "" : "<meta name=\"robots\" content=\"noindex\" />");

        html = html.replaceAll("(?is)<title>.*?</title>", "");
        html = html.replaceAll("(?is)<meta\\s+name=\"description\"[^>]*>", "");
        return html.replace("</head>", tags + "</head>");
    }

    private record Meta(String title, String description, String url, String image, String type, boolean indexable) {}

    private Meta metaFor(String path) {
        String base = properties.baseUrl();
        Matcher conversationMatcher = CONVERSATION.matcher(path);
        if (conversationMatcher.matches()) {
            Profile profile = findProfile(conversationMatcher.group(1));
            UUID id;
            try {
                id = UUID.fromString(conversationMatcher.group(2));
            } catch (IllegalArgumentException ex) {
                id = null;
            }
            if (profile != null && id != null) {
                Conversation conversation = conversations.findById(id).orElse(null);
                if (conversation != null && conversation.isPublished() && conversation.getProfileId().equals(profile.getId())) {
                    List<Message> approved = messages.findByConversationIdOrderByPositionAsc(id).stream()
                            .filter(Message::isApproved).toList();
                    String question = approved.stream().filter(Message::isAnonymous).map(Message::getContent).findFirst().orElse("");
                    String answer = approved.stream().filter(m -> Message.OWNER.equals(m.getSenderType()))
                            .map(Message::getContent).findFirst().orElse(null);
                    String description = answer == null
                            ? "Anonim: " + shorten(question, 180)
                            : "Anonim: " + shorten(question, 110) + " — " + profile.getDisplayName() + ": " + shorten(answer, 110);
                    return new Meta(
                            profile.getDisplayName() + " anonim bir mesajı yanıtladı · Ask",
                            description,
                            base + "/" + profile.getUsername() + "/c/" + id,
                            base + "/api/og/conversations/" + id + ".png",
                            "article",
                            true);
                }
            }
            return new Meta(DEFAULT_TITLE, DEFAULT_DESCRIPTION, base + path, base + "/api/og/default.png", "website", false);
        }

        Matcher profileMatcher = PROFILE.matcher(path);
        if (profileMatcher.matches() && !UsernamePolicy.reserved(profileMatcher.group(1))) {
            Profile profile = findProfile(profileMatcher.group(1));
            if (profile != null) {
                String bio = profile.getBiography() == null || profile.getBiography().isBlank()
                        ? profile.getQuestionPrompt()
                        : profile.getBiography();
                return new Meta(
                        profile.getDisplayName() + " (@" + profile.getUsername() + ") · Ask",
                        shorten(bio, 180) + " · Anonim mesaj gönder.",
                        base + "/" + profile.getUsername(),
                        base + "/api/og/profiles/" + profile.getUsername() + ".png",
                        "profile",
                        true);
            }
        }

        boolean privateRoute = path.startsWith("/panel") || path.startsWith("/gelen-kutum")
                || path.startsWith("/moderasyon") || path.startsWith("/baslangic");
        return new Meta(DEFAULT_TITLE, DEFAULT_DESCRIPTION, base + (path.equals("/") ? "/" : path),
                base + "/api/og/default.png", "website", !privateRoute);
    }

    private Profile findProfile(String username) {
        if (username == null || !UsernamePolicy.validFormat(username) || UsernamePolicy.reserved(username)) {
            return null;
        }
        return profiles.findByUsernameNormalized(UsernamePolicy.normalize(username)).orElse(null);
    }

    private String loadIndex() {
        String dir = properties.frontendDir();
        if (dir != null && !dir.isBlank()) {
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

    private ResponseEntity<byte[]> png(byte[] bytes) {
        return ResponseEntity.status(HttpStatus.OK)
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.maxAge(10, TimeUnit.MINUTES).cachePublic())
                .body(bytes);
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
