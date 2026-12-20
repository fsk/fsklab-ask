package codes.fsk.ask.moderation;

import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.config.AppProperties;
import jakarta.annotation.PostConstruct;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

@Service
public class ContentModerationService {

    private static final Locale TR = Locale.forLanguageTag("tr-TR");
    private static final Pattern URL = Pattern.compile("(?i)(https?://|www\\.)\\S+");
    private static final Pattern REPEATED = Pattern.compile("(.)\\1{9,}");
    private static final Pattern CONTROLS = Pattern.compile("[\\p{Cntrl}&&[^\\n\\t]]");

    private final AppProperties properties;
    private final Set<String> words = new HashSet<>();

    public ContentModerationService(AppProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void load() throws Exception {
        ClassPathResource resource = new ClassPathResource("moderation/profanity-tr.txt");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            reader.lines()
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .map(this::normalize)
                    .forEach(words::add);
        }
        String extra = properties.moderation().extraProfanityWords();
        if (extra != null && !extra.isBlank()) {
            Arrays.stream(extra.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(this::normalize)
                    .forEach(words::add);
        }
    }

    public String cleanMessage(String raw) {
        if (raw == null) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Mesaj boş olamaz.");
        }
        String cleaned = CONTROLS.matcher(raw.replace("\r\n", "\n").replace('\r', '\n')).replaceAll("");
        cleaned = cleaned.strip();
        cleaned = cleaned.replaceAll("\\n{3,}", "\n\n");
        int max = properties.limits().messageMaxLength();
        if (cleaned.isEmpty()) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Mesaj boş olamaz.");
        }
        if (cleaned.codePointCount(0, cleaned.length()) > max) {
            throw ApiException.badRequest("MESSAGE_TOO_LONG", "Mesaj en fazla " + max + " karakter olabilir.");
        }
        return cleaned;
    }

    public String cleanText(String raw, int max, String fieldMessage) {
        if (raw == null) {
            return null;
        }
        String cleaned = CONTROLS.matcher(raw.replace("\r\n", "\n")).replaceAll("").strip();
        if (cleaned.codePointCount(0, cleaned.length()) > max) {
            throw ApiException.badRequest("VALIDATION_ERROR", fieldMessage);
        }
        return cleaned.isEmpty() ? null : cleaned;
    }

    public boolean containsProfanity(String content) {
        if (!properties.moderation().profanityEnabled() || content == null) {
            return false;
        }
        String normalized = normalize(content);
        String[] tokens = normalized.split("[^\\p{L}\\p{N}]+");
        for (String token : tokens) {
            if (token.isEmpty()) {
                continue;
            }
            if (words.contains(token)) {
                return true;
            }
            String collapsed = token.replaceAll("(.)\\1+", "$1");
            if (words.contains(collapsed)) {
                return true;
            }
        }
        String compact = normalized.replaceAll("[^\\p{L}\\p{N}]+", "");
        for (String word : words) {
            if (word.length() >= 5 && word.contains(" ") && normalized.contains(word)) {
                return true;
            }
            if (word.length() >= 6 && !word.contains(" ") && compact.contains(word) && compact.length() <= word.length() + 4) {
                return true;
            }
        }
        return false;
    }

    public boolean looksLikeSpam(String content) {
        if (content == null) {
            return false;
        }
        long links = URL.matcher(content).results().count();
        if (links >= 3) {
            return true;
        }
        return REPEATED.matcher(content).find();
    }

    public boolean rejectProfanity() {
        return "REJECT".equalsIgnoreCase(properties.moderation().profanityAction());
    }

    private String normalize(String input) {
        String value = input.toLowerCase(TR);
        value = value
                .replace('ı', 'i')
                .replace('İ', 'i')
                .replace('ş', 's')
                .replace('ğ', 'g')
                .replace('ü', 'u')
                .replace('ö', 'o')
                .replace('ç', 'c')
                .replace('0', 'o')
                .replace('1', 'i')
                .replace('3', 'e')
                .replace('4', 'a')
                .replace('@', 'a')
                .replace('$', 's');
        value = Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return value;
    }
}
