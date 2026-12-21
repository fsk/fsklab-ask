package codes.fsk.ask.storage;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StorageObjectRepository extends JpaRepository<StorageObject, UUID> {

    Optional<StorageObject> findByStorageTypeAndObjectKey(String storageType, String objectKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from StorageObject o where o.storageType = :storageType and o.objectKey = :objectKey")
    Optional<StorageObject> findLocked(@Param("storageType") String storageType, @Param("objectKey") String objectKey);

    List<StorageObject> findByProfileId(UUID profileId);

    @Query("""
            select o from StorageObject o
              where o.status in ('DELETE_PENDING', 'PENDING', 'DELETING', 'DELETED')
              and o.nextAttemptAt <= :now
            order by o.nextAttemptAt
            """)
    List<StorageObject> findCleanupCandidates(@Param("now") Instant now, Pageable pageable);

    @Query("""
            select count(p) from Profile p
            where p.avatarObjectKey = :key and p.avatarStorage = :storage
            """)
    long countActiveReferences(@Param("key") String key, @Param("storage") String storage);
}
