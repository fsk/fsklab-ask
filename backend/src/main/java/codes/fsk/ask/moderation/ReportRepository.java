package codes.fsk.ask.moderation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReportRepository extends JpaRepository<Report, UUID> {

    List<Report> findByStatusOrderByCreatedAtDesc(String status, Pageable pageable);

    List<Report> findAllByOrderByCreatedAtDesc(Pageable pageable);

    long countByStatus(String status);

    @Modifying
    @Query("delete from Report r where r.status <> 'OPEN' and r.resolvedAt < :before")
    int deleteResolvedBefore(@Param("before") Instant before);
}
