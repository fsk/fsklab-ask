package codes.fsk.ask.profile;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProfileRepository extends JpaRepository<Profile, UUID> {

    Optional<Profile> findByUsernameNormalized(String usernameNormalized);

    Optional<Profile> findByUserId(UUID userId);

    boolean existsByUsernameNormalized(String usernameNormalized);

    boolean existsByUserId(UUID userId);

    @Query("""
            select p from Profile p
            where p.usernameNormalized like concat(:prefix, '%')
               or lower(p.displayName) like concat('%', :term, '%')
            order by
              case when p.usernameNormalized = :term then 0
                   when p.usernameNormalized like concat(:term, '%') then 1
                   else 2 end,
              p.usernameNormalized
            """)
    List<Profile> search(@Param("term") String term, @Param("prefix") String prefix, Pageable pageable);
}
