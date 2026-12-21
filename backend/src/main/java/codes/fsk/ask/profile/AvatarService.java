package codes.fsk.ask.profile;

import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.storage.StorageCleanupService;
import codes.fsk.ask.storage.StorageKeys;
import codes.fsk.ask.storage.StorageRegistry;
import codes.fsk.ask.storage.StorageService;
import codes.fsk.ask.user.UserAccount;
import codes.fsk.ask.user.UserRepository;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AvatarService {

    private final ProfileRepository profiles;
    private final UserRepository users;
    private final AvatarImageProcessor processor;
    private final StorageRegistry storage;
    private final StorageCleanupService cleanup;
    private final ProfileService profileService;
    private final TransactionTemplate transactions;

    public AvatarService(ProfileRepository profiles, UserRepository users, AvatarImageProcessor processor,
                         StorageRegistry storage, StorageCleanupService cleanup, ProfileService profileService,
                         PlatformTransactionManager transactionManager) {
        this.profiles = profiles;
        this.users = users;
        this.processor = processor;
        this.storage = storage;
        this.cleanup = cleanup;
        this.profileService = profileService;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public ProfileService.OwnerProfile upload(UUID userId, MultipartFile file) {
        byte[] image = processor.process(file);
        Snapshot snapshot = transactions.execute(status -> snapshot(userId));
        StorageService target = storage.active();
        String storageType = target.type();
        String key = StorageKeys.avatarKey(snapshot.username());
        UUID profileId = snapshot.profileId();
        cleanup.registerPending(profileId, key, storageType);
        try {
            target.upload(key, image, "image/webp");
            target.metadata(key);
        } catch (RuntimeException ex) {
            cleanup.queueDeletion(profileId, key, storageType);
            throw storageUnavailable();
        }

        UUID newVersion = UUID.randomUUID();
        Replacement result;
        try {
            result = transactions.execute(status -> replace(userId, snapshot, key, storageType, newVersion));
        } catch (RuntimeException ex) {
            cleanup.queueDeletion(profileId, key, storageType);
            if (ex instanceof ApiException apiException) {
                throw apiException;
            }
            if (ex instanceof ObjectOptimisticLockingFailureException) {
                throw profileChanged();
            }
            throw ex;
        }
        if (result.previousKey() != null) {
            cleanup.attemptDeletion(result.previousStorage(), result.previousKey());
        }
        return profileService.ownerProfile(userId);
    }

    public ProfileService.OwnerProfile remove(UUID userId) {
        Replacement result = transactions.execute(status -> {
            Profile profile = lockedProfile(userId);
            String previousKey = profile.getAvatarObjectKey();
            String previousStorage = profile.getAvatarStorage();
            if (previousKey != null) {
                cleanup.markForDeletion(profile.getId(), previousKey, previousStorage);
            }
            profile.setStoredAvatar(null, null, null);
            profile.setAvatar(null, "NONE");
            profiles.saveAndFlush(profile);
            return new Replacement(previousKey, previousStorage);
        });
        if (result.previousKey() != null) {
            cleanup.attemptDeletion(result.previousStorage(), result.previousKey());
        }
        return profileService.ownerProfile(userId);
    }

    private Replacement replace(UUID userId, Snapshot snapshot, String key, String storageType, UUID newVersion) {
        Profile profile = lockedProfile(userId);
        boolean changed = profile.getVersion() != snapshot.version()
                || !profile.getUsernameNormalized().equals(snapshot.username())
                || !Objects.equals(profile.getAvatarObjectKey(), snapshot.objectKey());
        if (changed) {
            cleanup.markForDeletion(profile.getId(), key, storageType);
            throw profileChanged();
        }
        boolean activated = cleanup.activate(key, storageType);
        if (!activated) {
            throw profileChanged();
        }
        String previousKey = profile.getAvatarObjectKey();
        String previousStorage = profile.getAvatarStorage();
        if (previousKey != null) {
            cleanup.markForDeletion(profile.getId(), previousKey, previousStorage);
        }
        profile.setStoredAvatar(key, storageType, newVersion);
        profiles.saveAndFlush(profile);
        return new Replacement(previousKey, previousStorage);
    }

    private Snapshot snapshot(UUID userId) {
        Profile profile = profiles.findByUserId(userId)
                .orElseThrow(() -> ApiException.notFound("Önce profilini oluşturmalısın."));
        requireActiveUser(userId);
        return new Snapshot(profile.getId(), profile.getUsernameNormalized(), profile.getVersion(),
                profile.getAvatarObjectKey());
    }

    private Profile lockedProfile(UUID userId) {
        requireActiveUser(userId);
        return profiles.findLockedByUserId(userId)
                .orElseThrow(() -> ApiException.notFound("Önce profilini oluşturmalısın."));
    }

    private void requireActiveUser(UUID userId) {
        UserAccount user = users.findById(userId).orElse(null);
        boolean inactive = user == null || user.isDeleted();
        if (inactive) {
            throw ApiException.unauthorized("Oturum bulunamadı.");
        }
    }

    static ApiException storageUnavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STORAGE_UNAVAILABLE",
                "Profil fotoğrafı şu anda kaydedilemedi. Lütfen tekrar dene.");
    }

    static ApiException profileChanged() {
        return ApiException.conflict("PROFILE_CHANGED",
                "Profilin bu işlem sırasında değişti. Lütfen tekrar dene.");
    }

    record Snapshot(UUID profileId, String username, long version, String objectKey) {}

    record Replacement(String previousKey, String previousStorage) {}
}
