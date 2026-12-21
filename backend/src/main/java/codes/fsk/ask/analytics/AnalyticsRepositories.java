package codes.fsk.ask.analytics;

import codes.fsk.ask.analytics.AnalyticsEntities.ProfileView;
import codes.fsk.ask.analytics.AnalyticsEntities.ShareEvent;
import codes.fsk.ask.analytics.AnalyticsEntities.UserActivity;
import codes.fsk.ask.analytics.AnalyticsEntities.UserActivityId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public final class AnalyticsRepositories {
    private AnalyticsRepositories() {}

    public interface ProfileViewRepository extends JpaRepository<ProfileView, UUID> {
        long countByProfileId(UUID profileId);

        boolean existsByProfileIdAndViewerHashAndViewedOn(UUID profileId, String viewerHash, LocalDate viewedOn);

        @Modifying(flushAutomatically = true)
        @Query(value = """
                insert into profile_views (id, profile_id, viewer_hash, viewed_on, created_at)
                values (:id, :profileId, :viewerHash, :viewedOn, :createdAt)
                on conflict (profile_id, viewer_hash, viewed_on) do nothing
                """, nativeQuery = true)
        int insertIfAbsent(@Param("id") UUID id,
                           @Param("profileId") UUID profileId,
                           @Param("viewerHash") String viewerHash,
                           @Param("viewedOn") LocalDate viewedOn,
                           @Param("createdAt") Instant createdAt);

        @Modifying
        @Query(value = "delete from profile_views where created_at < :before", nativeQuery = true)
        int deleteOlderThan(@Param("before") Instant before);

        @Query(value = """
                select cast(created_at at time zone 'UTC' as date) as day, count(*)
                from profile_views
                where profile_id = :profileId and created_at >= :since
                group by day order by day
                """, nativeQuery = true)
        List<Object[]> dailyForProfile(@Param("profileId") UUID profileId, @Param("since") Instant since);
    }

    public interface ShareEventRepository extends JpaRepository<ShareEvent, UUID> {
        long countByProfileId(UUID profileId);

        long countByCreatedAtGreaterThanEqual(Instant since);

        @Query(value = """
                select cast(created_at at time zone 'UTC' as date) as day, count(*)
                from share_events
                where created_at >= :since
                group by day order by day
                """, nativeQuery = true)
        List<Object[]> daily(@Param("since") Instant since);
    }

    public interface UserActivityRepository extends JpaRepository<UserActivity, UserActivityId> {
        long countByActivityOn(LocalDate activityOn);

        @Modifying(flushAutomatically = true)
        @Query(value = """
                insert into user_activity (user_id, activity_on)
                values (:userId, :activityOn)
                on conflict (user_id, activity_on) do nothing
                """, nativeQuery = true)
        int insertIfAbsent(@Param("userId") UUID userId, @Param("activityOn") LocalDate activityOn);

        @Query(value = "select activity_on, count(*) from user_activity where activity_on >= :since group by activity_on order by activity_on", nativeQuery = true)
        List<Object[]> daily(@Param("since") LocalDate since);

        @Modifying
        @Query(value = "delete from user_activity where activity_on < :before", nativeQuery = true)
        int deleteOlderThan(@Param("before") LocalDate before);
    }
}
