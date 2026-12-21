package codes.fsk.ask.profile;

import codes.fsk.ask.auth.CurrentUser;
import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.conversation.Conversation;
import codes.fsk.ask.conversation.ConversationRepository;
import codes.fsk.ask.conversation.DatabaseLocks;
import codes.fsk.ask.moderation.ContentModerationService;
import codes.fsk.ask.storage.StorageCleanupService;
import codes.fsk.ask.storage.StorageException;
import codes.fsk.ask.storage.StorageKeys;
import codes.fsk.ask.storage.StorageRegistry;
import codes.fsk.ask.storage.StorageObjectRepository;
import codes.fsk.ask.storage.StorageService;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import codes.fsk.ask.user.UserAccount;
import codes.fsk.ask.user.UserRepository;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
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
    private final StorageRegistry storage;
    private final StorageCleanupService cleanup;
    private final StorageObjectRepository storageObjects;
    private final AvatarImageProcessor processor;
    private final DatabaseLocks locks;
    private final TransactionTemplate transactions;
    private final ContentModerationService moderation;
    private final CurrentUser currentUser;
    private final AppProperties properties;

    public ProfileService(ProfileRepository profiles, ProfileSettingsRepository settings, UserRepository users,
                          ConversationRepository conversations, StorageRegistry storage, StorageCleanupService cleanup,
                          StorageObjectRepository storageObjects,
                          AvatarImageProcessor processor, DatabaseLocks locks, ContentModerationService moderation,
                          CurrentUser currentUser, AppProperties properties,
                          PlatformTransactionManager transactionManager) {
        this.profiles = profiles;
        this.settings = settings;
        this.users = users;
        this.conversations = conversations;
        this.storage = storage;
        this.cleanup = cleanup;
        this.storageObjects = storageObjects;
        this.processor = processor;
        this.locks = locks;
        this.moderation = moderation;
        this.currentUser = currentUser;
        this.properties = properties;
        this.transactions = new TransactionTemplate(transactionManager);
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
            boolean ownUsername = own != null && own.getUsernameNormalized().equals(normalized);
            if (ownUsername) {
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

        String normalizedUsername = UsernamePolicy.normalize(username);
        locks.lockUsername(normalizedUsername);
        if (profiles.existsByUsernameNormalized(normalizedUsername)) {
            throw usernameTaken();
        }
        Profile profile = new Profile(userId, username, displayName, avatarUrl, avatarSource, biography, prompt);
        try {
            profile = profiles.saveAndFlush(profile);
        } catch (DataIntegrityViolationException ex) {
            throw usernameTaken();
        }
        ProfileSettings profileSettings = new ProfileSettings(profile.getId());
        settings.save(profileSettings);
        return ownerProfile(profile);
    }

    public OwnerProfile update(UUID userId, UpdateProfileRequest request) {
        Profile current = requireByUser(userId);
        boolean usernameProvided = request.username() != null;
        String requestedUsername = null;
        if (usernameProvided) {
            requestedUsername = requireUsername(request.username());
        }
        String normalized = requestedUsername == null ? null : UsernamePolicy.normalize(requestedUsername);
        boolean usernameChanged = normalized != null && !normalized.equals(current.getUsernameNormalized());
        if (!usernameChanged) {
            return transactions.execute(status -> updateFields(userId, request, null, null, null, null));
        }
        boolean taken = profiles.existsByUsernameNormalized(normalized);
        if (taken) {
            throw usernameTaken();
        }

        String sourceKey = current.getAvatarObjectKey();
        String sourceStorage = current.getAvatarStorage();
        long expectedVersion = current.getVersion();
        UUID profileId = current.getId();
        boolean migrateImage = sourceKey != null && sourceStorage != null;
        String targetKey = null;
        String targetStorage = null;
        if (migrateImage) {
            StorageService destination = storage.active();
            targetStorage = destination.type();
            targetKey = StorageKeys.avatarKey(normalized);
            cleanup.registerPending(profileId, targetKey, targetStorage);
            try {
                copyAvatar(sourceKey, sourceStorage, targetKey, destination);
                destination.metadata(targetKey);
            } catch (RuntimeException ex) {
                cleanup.queueDeletion(profileId, targetKey, targetStorage);
                throw AvatarService.storageUnavailable();
            }
        }

        String copiedKey = targetKey;
        String copiedStorage = targetStorage;
        try {
            OwnerProfile result = transactions.execute(status -> updateFields(
                    userId, request, normalized, new Migration(expectedVersion, sourceKey, copiedKey, copiedStorage),
                    copiedKey, copiedStorage));
            if (migrateImage) {
                cleanup.attemptDeletion(sourceStorage, sourceKey);
            }
            return result;
        } catch (RuntimeException ex) {
            if (copiedKey != null) {
                cleanup.queueDeletion(profileId, copiedKey, copiedStorage);
            }
            if (ex instanceof DataIntegrityViolationException) {
                throw usernameTaken();
            }
            if (ex instanceof ObjectOptimisticLockingFailureException) {
                throw AvatarService.profileChanged();
            }
            throw ex;
        }
    }

    private OwnerProfile updateFields(UUID userId, UpdateProfileRequest request, String newUsername,
                                      Migration migration, String copiedKey, String copiedStorage) {
        UserAccount account = users.findById(userId).orElse(null);
        boolean inactive = account == null || account.isDeleted();
        if (inactive) {
            throw ApiException.unauthorized("Oturum bulunamadı.");
        }
        if (newUsername != null) {
            locks.lockUsername(newUsername);
        }
        Profile profile = profiles.findLockedByUserId(userId)
                .orElseThrow(() -> ApiException.notFound("Önce profilini oluşturmalısın."));
        if (newUsername != null) {
            boolean concurrentChange = profile.getVersion() != migration.expectedVersion()
                    || !Objects.equals(profile.getAvatarObjectKey(), migration.sourceKey());
            if (concurrentChange) {
                throw AvatarService.profileChanged();
            }
            boolean usernameTaken = profiles.existsByUsernameNormalized(newUsername);
            if (usernameTaken) {
                throw usernameTaken();
            }
            profile.setUsername(newUsername);
            if (copiedKey != null) {
                boolean activated = cleanup.activate(copiedKey, copiedStorage);
                if (!activated) {
                    throw AvatarService.profileChanged();
                }
                cleanup.markForDeletion(profile.getId(), migration.sourceKey(), profile.getAvatarStorage());
                profile.setStoredAvatar(copiedKey, copiedStorage, UUID.randomUUID());
            }
        } else if (request.username() != null) {
            String normalizedRequest = UsernamePolicy.normalize(requireUsername(request.username()));
            boolean changedMeanwhile = !normalizedRequest.equals(profile.getUsernameNormalized());
            if (changedMeanwhile) {
                throw AvatarService.profileChanged();
            }
        }
        if (request.displayName() != null) {
            String displayName = requireDisplayName(request.displayName());
            profile.setDisplayName(displayName);
        }
        if (request.biography() != null) {
            String biography = moderation.cleanText(request.biography(), 200, "Biyografi en fazla 200 karakter olabilir.");
            profile.setBiography(biography);
        }
        if (request.questionPrompt() != null) {
            String prompt = promptOrDefault(request.questionPrompt());
            profile.setQuestionPrompt(prompt);
        }
        try {
            profiles.saveAndFlush(profile);
        } catch (DataIntegrityViolationException ex) {
            throw usernameTaken();
        }
        return ownerProfile(profile);
    }

    private void copyAvatar(String sourceKey, String sourceStorage, String targetKey, StorageService destination) {
        boolean sameStorage = sourceStorage.equals(destination.type());
        boolean legacy = "legacy".equals(sourceStorage);
        if (sameStorage && !legacy) {
            destination.copy(sourceKey, targetKey);
            return;
        }
        StorageService source = storage.forType(sourceStorage);
        byte[] content;
        try (StorageService.StoredObject object = source.download(sourceKey)) {
            content = object.content().readAllBytes();
        } catch (IOException ex) {
            throw new StorageException("Profil fotoğrafı okunamadı.", false, ex);
        }
        if (legacy) {
            content = processor.process(content);
        }
        destination.upload(targetKey, content, "image/webp");
    }

    private record Migration(long expectedVersion, String sourceKey, String targetKey, String targetStorage) {}

    @Transactional
    public OwnerProfile updateSettings(UUID userId, SettingsRequest request) {
        Profile profile = requireByUser(userId);
        UUID profileId = profile.getId();
        ProfileSettings current = settings.findById(profileId).orElseGet(() -> new ProfileSettings(profileId));
        boolean visibilityMissing = request.visibilityMode() == null;
        String mode = visibilityMissing ? current.getVisibilityMode() : request.visibilityMode();
        if (!VISIBILITY.contains(mode)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Geçersiz görünürlük ayarı.",
                    Map.of("visibilityMode", "Geçersiz görünürlük ayarı."));
        }
        boolean anonymousSettingMissing = request.anonymousMessagesEnabled() == null;
        boolean enabled = anonymousSettingMissing
                ? current.isAnonymousMessagesEnabled()
                : request.anonymousMessagesEnabled();
        current.update(mode, enabled);
        settings.save(current);
        return ownerProfile(profile);
    }

    @Transactional(readOnly = true)
    public PublicProfile publicProfile(String username) {
        Profile profile = requirePublic(username);
        UUID profileId = profile.getId();
        ProfileSettings profileSettings = settings.findById(profileId).orElseGet(() -> new ProfileSettings(profileId));
        Optional<UUID> userId = currentUser.userId();
        boolean owner = userId.map(profile.getUserId()::equals).orElse(false);
        long published = conversations.countByProfileIdAndStatus(profile.getId(), Conversation.PUBLISHED);
        boolean anonymousMessagesEnabled = profileSettings.isAnonymousMessagesEnabled();
        String publicProfileUrl = profileUrl(profile);
        return new PublicProfile(
                profile.getUsername(),
                profile.getDisplayName(),
                profile.publicAvatarUrl(),
                profile.getBiography(),
                profile.getQuestionPrompt(),
                published,
                anonymousMessagesEnabled,
                publicProfileUrl,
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
        if (term.isEmpty()) {
            return List.of();
        }
        if (term.length() > 50) {
            term = term.substring(0, 50);
        }
        term = term.replace("%", "").replace("_", "\\_");
        String prefix = term.replace("\\_", "_");
        PageRequest page = PageRequest.of(0, 8);
        return profiles.search(term, prefix, page).stream()
                .map(p -> {
                    String url = profileUrl(p);
                    return new SearchResult(p.getUsername(), p.getDisplayName(), p.publicAvatarUrl(), p.getBiography(), url);
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public OwnerProfile ownerProfile(UUID userId) {
        Profile profile = requireByUser(userId);
        return ownerProfile(profile);
    }

    public OwnerProfile ownerProfile(Profile profile) {
        UUID profileId = profile.getId();
        ProfileSettings profileSettings = settings.findById(profileId).orElseGet(() -> new ProfileSettings(profileId));
        String ownerProfileUrl = profileUrl(profile);
        return new OwnerProfile(
                profile.getId(),
                profile.getUsername(),
                profile.getDisplayName(),
                profile.publicAvatarUrl(),
                profile.getAvatarSource(),
                profile.getBiography(),
                profile.getQuestionPrompt(),
                ownerProfileUrl,
                profileSettings.getVisibilityMode(),
                profileSettings.isAnonymousMessagesEnabled());
    }

    public Profile requirePublic(String username) {
        boolean invalidUsername = username == null
                || UsernamePolicy.reserved(username)
                || !UsernamePolicy.validFormat(username);
        if (invalidUsername) {
            throw ApiException.notFound("Profil bulunamadı.");
        }
        String normalized = UsernamePolicy.normalize(username);
        return profiles.findByUsernameNormalized(normalized)
                .orElseThrow(() -> ApiException.notFound("Profil bulunamadı."));
    }

    public Profile requireByUser(UUID userId) {
        return profiles.findByUserId(userId)
                .orElseThrow(() -> ApiException.notFound("Önce profilini oluşturmalısın."));
    }

    public ProfileSettings settingsFor(Profile profile) {
        UUID profileId = profile.getId();
        return settings.findById(profileId).orElseGet(() -> new ProfileSettings(profileId));
    }

    public String profileUrl(Profile profile) {
        return properties.baseUrl() + "/" + profile.getUsername();
    }

    /** Hesap silme transaction'ı içinde çağrılır; nesneler commit sonrasında silinir. */
    public void queueAvatarDeletion(Profile profile) {
        if (profile.getAvatarObjectKey() != null) {
            cleanup.markForDeletion(profile.getId(), profile.getAvatarObjectKey(), profile.getAvatarStorage());
        }
        for (var object : storageObjects.findByProfileId(profile.getId())) {
            if (!"DELETING".equals(object.getStatus())) {
                cleanup.markForDeletion(profile.getId(), object.getObjectKey(), object.getStorageType());
            }
        }
    }

    public void cleanupAfterAccountDeletion(UUID userId) {
        cleanup.retryPendingCleanup();
    }

    private String requireUsername(String username) {
        String error = UsernamePolicy.validationError(username);
        if (error != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_USERNAME", error, Map.of("username", error));
        }
        return UsernamePolicy.normalize(username);
    }

    private String requireDisplayName(String displayName) {
        String cleaned = moderation.cleanText(displayName, 50, "Görünen ad en fazla 50 karakter olabilir.");
        boolean displayNameTooShort = cleaned == null || cleaned.codePointCount(0, cleaned.length()) < 2;
        if (displayNameTooShort) {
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
