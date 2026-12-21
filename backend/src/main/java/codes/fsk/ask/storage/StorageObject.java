package codes.fsk.ask.storage;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "storage_objects")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StorageObject {

    public static final String PENDING = "PENDING";
    public static final String ACTIVE = "ACTIVE";
    public static final String DELETE_PENDING = "DELETE_PENDING";
    public static final String DELETING = "DELETING";
    public static final String DELETED = "DELETED";

    @Id
    private UUID id;

    @Column(name = "profile_id")
    private UUID profileId;

    @Column(name = "object_key", nullable = false, length = 500)
    private String objectKey;

    @Column(name = "storage_type", nullable = false, length = 20)
    private String storageType;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public StorageObject(UUID profileId, String objectKey, String storageType, String status, Instant nextAttemptAt) {
        Instant now = Instant.now();
        this.id = UUID.randomUUID();
        this.profileId = profileId;
        this.objectKey = objectKey;
        this.storageType = storageType;
        this.status = status;
        this.nextAttemptAt = nextAttemptAt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void setStatus(String status) {
        this.status = status;
        this.updatedAt = Instant.now();
    }

    public void scheduleRetry(Instant nextAttemptAt) {
        this.attempts = this.attempts + 1;
        this.nextAttemptAt = nextAttemptAt;
        this.updatedAt = Instant.now();
    }

    public void markDeletePending(Instant when) {
        this.status = DELETE_PENDING;
        this.nextAttemptAt = when;
        this.updatedAt = Instant.now();
    }
}
