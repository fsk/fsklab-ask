package codes.fsk.ask.storage;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class StorageCleanupService {

    private static final Logger log = LoggerFactory.getLogger(StorageCleanupService.class);
    private static final Duration PENDING_GRACE = Duration.ofMinutes(15);

    private final StorageObjectRepository objects;
    private final StorageRegistry storage;
    private final TransactionTemplate transactions;

    public StorageCleanupService(StorageObjectRepository objects, StorageRegistry storage,
                                 PlatformTransactionManager transactionManager) {
        this.objects = objects;
        this.storage = storage;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public void registerPending(UUID profileId, String key, String storageType) {
        transactions.executeWithoutResult(status -> {
            Instant eligible = Instant.now().plus(PENDING_GRACE);
            objects.save(new StorageObject(profileId, key, storageType, StorageObject.PENDING, eligible));
        });
    }

    public void queueDeletion(UUID profileId, String key, String storageType) {
        if (key == null || storageType == null) {
            return;
        }
        transactions.executeWithoutResult(status -> markForDeletion(profileId, key, storageType));
        attemptDeletion(storageType, key);
    }

    public void markForDeletion(UUID profileId, String key, String storageType) {
        if (key == null || storageType == null) {
            return;
        }
        StorageObject object = objects.findByStorageTypeAndObjectKey(storageType, key)
                .orElseGet(() -> new StorageObject(profileId, key, storageType, StorageObject.DELETE_PENDING, Instant.now()));
        object.markDeletePending(Instant.now());
        objects.save(object);
    }

    /** Çağıran işlemin transaction'ı içinde çağrılır. Temizlik başlamışsa nesne etkinleştirilmez. */
    public boolean activate(String key, String storageType) {
        StorageObject object = objects.findLocked(storageType, key).orElse(null);
        if (object == null) {
            return false;
        }
        boolean claimable = StorageObject.PENDING.equals(object.getStatus());
        if (!claimable) {
            return false;
        }
        object.setStatus(StorageObject.ACTIVE);
        objects.save(object);
        return true;
    }

    public void attemptDeletion(String storageType, String key) {
        Claim claim = transactions.execute(status -> claimDeletion(storageType, key));
        if (claim == null) {
            return;
        }
        UUID id = claim.id();
        try {
            storage.forType(storageType).delete(key);
            transactions.executeWithoutResult(status -> objects.findById(id).ifPresent(current -> {
                if (!StorageObject.DELETING.equals(current.getStatus())) {
                    return;
                }
                boolean tombstoneExpired = current.getCreatedAt().isBefore(Instant.now().minus(Duration.ofHours(24)))
                        && current.getUpdatedAt().isBefore(Instant.now().minus(Duration.ofHours(1)));
                if (tombstoneExpired || StorageObject.DELETED.equals(current.getStatus())) {
                    objects.delete(current);
                    return;
                }
                current.setStatus(StorageObject.DELETED);
                current.scheduleRetry(Instant.now().plus(Duration.ofHours(1)));
                objects.save(current);
            }));
        } catch (RuntimeException ex) {
            int attempts = claim.attempts();
            long delayMinutes = Math.min(60, 1L << Math.min(attempts, 6));
            Instant next = Instant.now().plus(Duration.ofMinutes(delayMinutes));
            transactions.executeWithoutResult(status -> objects.findById(id).ifPresent(current -> {
                if (StorageObject.DELETING.equals(current.getStatus())) {
                    current.markDeletePending(next);
                    current.scheduleRetry(next);
                    objects.save(current);
                }
            }));
            log.warn("Depolama nesnesi silinemedi, yeniden denenecek. storage={} attempts={}", storageType, attempts + 1);
        }
    }

    private Claim claimDeletion(String storageType, String key) {
        StorageObject object = objects.findLocked(storageType, key).orElse(null);
        if (object == null || StorageObject.ACTIVE.equals(object.getStatus())) {
            return null;
        }
        if (StorageObject.DELETED.equals(object.getStatus())) {
            boolean expired = object.getCreatedAt().isBefore(Instant.now().minus(Duration.ofHours(24)));
            if (expired) {
                objects.delete(object);
                return null;
            }
        }
        long references = objects.countActiveReferences(key, storageType);
        if (references > 0) {
            if (StorageObject.PENDING.equals(object.getStatus())) {
                object.setStatus(StorageObject.ACTIVE);
                objects.save(object);
            } else {
                objects.delete(object);
            }
            return null;
        }
        object.setStatus(StorageObject.DELETING);
        object.scheduleRetry(Instant.now().plus(Duration.ofMinutes(5)));
        objects.save(object);
        return new Claim(object.getId(), Math.max(0, object.getAttempts() - 1));
    }

    private record Claim(UUID id, int attempts) {}

    @Scheduled(fixedDelayString = "${app.storage.cleanup-interval-ms:60000}",
            initialDelayString = "${app.storage.cleanup-initial-delay-ms:60000}")
    public void retryPendingCleanup() {
        List<StorageObject> candidates = objects.findCleanupCandidates(Instant.now(), PageRequest.of(0, 100));
        for (StorageObject candidate : candidates) {
            attemptDeletion(candidate.getStorageType(), candidate.getObjectKey());
        }
    }
}
