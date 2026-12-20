package codes.fsk.ask.profile;

import codes.fsk.ask.auth.CurrentUser;
import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.conversation.Conversation;
import codes.fsk.ask.conversation.ConversationRepository;
import codes.fsk.ask.moderation.ContentModerationService;
import codes.fsk.ask.user.UserAccount;
import codes.fsk.ask.user.UserRepository;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ProfileService {

    public static final String DEFAULT_PROMPT = "Bana anonim olarak bir şey sor...";
    private static final Set<String> VISIBILITY = Set.of(
            ProfileSettings.AUTOMATIC_PUBLICATION,
            ProfileSettings.MANUAL_APPROVAL,
            ProfileSettings.ANSWERED_ONLY);

    private final ProfileRepository profiles;
    private final ProfileSettingsRepository settings;
    private final UserRepository users;
    private final ConversationRepository conversations;
    private final AvatarStorageService avatars;
    private final ContentModerationService moderation;
    private final CurrentUser currentUser;
    private final AppProperties properties;

    public ProfileService(ProfileRepository profiles, ProfileSettingsRepository settings, UserRepository users,
                          ConversationRepository conversations, AvatarStorageService avatars,
                          ContentModerationService moderation, CurrentUser currentUser, AppProperties properties) {
        this.profiles = profiles;
        this.settings = settings;
        this.users = users;
        this.conversations = conversations;
        this.avatars = avatars;
        this.moderation = moderation;
        this.currentUser = currentUser;
        this.properties = properties;
    }

    public record Availability(boolean available, String reason) {}

    public record PublicProfile(
            String username,
            String displayName,
            String avatarUrl,
            String biography,
            String questionPrompt,
            long publishedConversationCount,
            boolean anonymousMessagesEnabled,
            String profileUrl,
            boolean isOwner
    ) {}

    public record OwnerProfile(
            UUID id,
            String username,
            String displayName,
            String avatarUrl,
            String avatarSource,
            String biography,
            String questionPrompt,
            String profileUrl,
            String visibilityMode,
            boolean anonymousMessagesEnabled
    ) {}

    public record SearchResult(String username, String displayName, String avatarUrl, String biography, String profileUrl) {}

    public record OnboardingRequest(String username, String displayName, String biography, String questionPrompt) {}

    public record UpdateProfileRequest(String username, String displayName, String biography, String questionPrompt) {}

    public record SettingsRequest(String visibilityMode, Boolean anonymousMessagesEnabled) {}

    public Availability availability(String username) {
        String error = UsernamePolicy.validationError(username);
        if (error != null) {
            return new Availability(false, error);
        }
        String normalized = UsernamePolicy.normalize(username);
        UUID userId = currentUser.userId().orElse(null);
        if (userId != null) {
            Profile own = profiles.findByUserId(userId).orElse(null);
            if (own != null && own.getUsernameNormalized().equals(normalized)) {
                return new Availability(true, null);
            }
        }
        if (profiles.existsByUsernameNormalized(normalized)) {
            return new Availability(false, "Bu kullanıcı adı alınmış.");
        }
        return new Availability(true, null);
    }

    @Transactional
    public OwnerProfile onboard(UUID userId, OnboardingRequest request) {
        if (profiles.existsByUserId(userId)) {
            throw ApiException.conflict("ALREADY_ONBOARDED", "Profilin zaten oluşturulmuş.");
        }
        String username = requireUsername(request.username());
        String displayName = requireDisplayName(request.displayName());
        String biography = moderation.cleanText(request.biography(), 200, "Biyografi en fazla 200 karakter olabilir.");
        String prompt = promptOrDefault(request.questionPrompt());
        UserAccount user = users.findById(userId)
                .filter(account -> !account.isDeleted())
                .orElseThrow(() -> ApiException.unauthorized("Oturum bulunamadı."));

        String avatarUrl = null;
        String avatarSource = "NONE";

        if (profiles.existsByUsernameNormalized(UsernamePolicy.normalize(username))) {
            throw usernameTaken();
        }
        Profile profile = new Profile(userId, username, displayName, avatarUrl, avatarSource, biography, prompt);
        try {
            profile = profiles.saveAndFlush(profile);
        } catch (DataIntegrityViolationException ex) {
            throw usernameTaken();
        }
        settings.save(new ProfileSettings(profile.getId()));
        return ownerProfile(profile);
    }

    @Transactional
    public OwnerProfile update(UUID userId, UpdateProfileRequest request) {
        Profile profile = requireByUser(userId);
        if (request.username() != null && !request.username().isBlank()) {
            String username = requireUsername(request.username());
            String normalized = UsernamePolicy.normalize(username);
            if (!normalized.equals(profile.getUsernameNormalized()) && profiles.existsByUsernameNormalized(normalized)) {
                throw usernameTaken();
            }
            profile.setUsername(username);
        }
        if (request.displayName() != null) {
            profile.setDisplayName(requireDisplayName(request.displayName()));
        }
        if (request.biography() != null) {
            profile.setBiography(moderation.cleanText(request.biography(), 200, "Biyografi en fazla 200 karakter olabilir."));
        }
        if (request.questionPrompt() != null) {
            profile.setQuestionPrompt(promptOrDefault(request.questionPrompt()));
        }
        try {
            profiles.saveAndFlush(profile);
        } catch (DataIntegrityViolationException ex) {
            throw usernameTaken();
        }
        return ownerProfile(profile);
    }

    @Transactional
    public OwnerProfile updateSettings(UUID userId, SettingsRequest request) {
        Profile profile = requireByUser(userId);
        ProfileSettings current = settings.findById(profile.getId()).orElseGet(() -> new ProfileSettings(profile.getId()));
        String mode = request.visibilityMode() == null ? current.getVisibilityMode() : request.visibilityMode();
        if (!VISIBILITY.contains(mode)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Geçersiz görünürlük ayarı.",
                    Map.of("visibilityMode", "Geçersiz görünürlük ayarı."));
        }
        boolean enabled = request.anonymousMessagesEnabled() == null
                ? current.isAnonymousMessagesEnabled()
                : request.anonymousMessagesEnabled();
        current.update(mode, enabled);
        settings.save(current);
        return ownerProfile(profile);
    }

    @Transactional
    public OwnerProfile uploadAvatar(UUID userId, MultipartFile file) {
        Profile profile = requireByUser(userId);
        String url = avatars.store(profile.getId(), file);
        avatars.delete(profile.getAvatarUrl());
        profile.setAvatar(url, "UPLOAD");
        profiles.save(profile);
        return ownerProfile(profile);
    }

    @Transactional
    public OwnerProfile removeAvatar(UUID userId) {
        Profile profile = requireByUser(userId);
        avatars.delete(profile.getAvatarUrl());
        profile.setAvatar(null, "NONE");
        profiles.save(profile);
        return ownerProfile(profile);
    }

    @Transactional(readOnly = true)
    public PublicProfile publicProfile(String username) {
        Profile profile = requirePublic(username);
        ProfileSettings profileSettings = settings.findById(profile.getId()).orElseGet(() -> new ProfileSettings(profile.getId()));
        boolean owner = currentUser.userId().map(profile.getUserId()::equals).orElse(false);
        long published = conversations.countByProfileIdAndStatus(profile.getId(), Conversation.PUBLISHED);
        return new PublicProfile(
                profile.getUsername(),
                profile.getDisplayName(),
                profile.getAvatarUrl(),
                profile.getBiography(),
                profile.getQuestionPrompt(),
                published,
                profileSettings.isAnonymousMessagesEnabled(),
                profileUrl(profile),
                owner);
    }

    @Transactional(readOnly = true)
    public List<SearchResult> search(String query) {
        if (query == null) {
            return List.of();
        }
        String term = query.trim().toLowerCase(Locale.ROOT);
        if (term.startsWith("@")) {
            term = term.substring(1);
        }
        if (term.length() < 2) {
            return List.of();
        }
        if (term.length() > 50) {
            term = term.substring(0, 50);
        }
        term = term.replace("%", "").replace("_", "\\_");
        String prefix = term.replace("\\_", "_");
        return profiles.search(term, prefix, PageRequest.of(0, 8)).stream()
                .map(p -> new SearchResult(p.getUsername(), p.getDisplayName(), p.getAvatarUrl(), p.getBiography(), profileUrl(p)))
                .toList();
    }

    @Transactional(readOnly = true)
    public OwnerProfile ownerProfile(UUID userId) {
        return ownerProfile(requireByUser(userId));
    }

    public OwnerProfile ownerProfile(Profile profile) {
        ProfileSettings profileSettings = settings.findById(profile.getId()).orElseGet(() -> new ProfileSettings(profile.getId()));
        return new OwnerProfile(
                profile.getId(),
                profile.getUsername(),
                profile.getDisplayName(),
                profile.getAvatarUrl(),
                profile.getAvatarSource(),
                profile.getBiography(),
                profile.getQuestionPrompt(),
                profileUrl(profile),
                profileSettings.getVisibilityMode(),
                profileSettings.isAnonymousMessagesEnabled());
    }

    public Profile requirePublic(String username) {
        if (username == null || UsernamePolicy.reserved(username) || !UsernamePolicy.validFormat(username)) {
            throw ApiException.notFound("Profil bulunamadı.");
        }
        return profiles.findByUsernameNormalized(UsernamePolicy.normalize(username))
                .orElseThrow(() -> ApiException.notFound("Profil bulunamadı."));
    }

    public Profile requireByUser(UUID userId) {
        return profiles.findByUserId(userId)
                .orElseThrow(() -> ApiException.notFound("Önce profilini oluşturmalısın."));
    }

    public ProfileSettings settingsFor(Profile profile) {
        return settings.findById(profile.getId()).orElseGet(() -> new ProfileSettings(profile.getId()));
    }

    public String profileUrl(Profile profile) {
        return properties.baseUrl() + "/" + profile.getUsername();
    }

    public void deleteUploadedAvatar(UUID userId) {
        profiles.findByUserId(userId).ifPresent(profile -> avatars.delete(profile.getAvatarUrl()));
    }

    private String requireUsername(String username) {
        String error = UsernamePolicy.validationError(username);
        if (error != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_USERNAME", error, Map.of("username", error));
        }
        return username.trim();
    }

    private String requireDisplayName(String displayName) {
        String cleaned = moderation.cleanText(displayName, 50, "Görünen ad en fazla 50 karakter olabilir.");
        if (cleaned == null || cleaned.codePointCount(0, cleaned.length()) < 2) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Görünen ad en az 2 karakter olmalı.",
                    Map.of("displayName", "Görünen ad en az 2 karakter olmalı."));
        }
        return cleaned.replace("\n", " ");
    }

    private String promptOrDefault(String prompt) {
        String cleaned = moderation.cleanText(prompt, 160, "Soru metni en fazla 160 karakter olabilir.");
        if (cleaned == null) {
            return DEFAULT_PROMPT;
        }
        return cleaned.replace("\n", " ");
    }

    private ApiException usernameTaken() {
        return new ApiException(HttpStatus.CONFLICT, "USERNAME_TAKEN", "Bu kullanıcı adı alınmış.",
                Map.of("username", "Bu kullanıcı adı alınmış."));
    }
}
