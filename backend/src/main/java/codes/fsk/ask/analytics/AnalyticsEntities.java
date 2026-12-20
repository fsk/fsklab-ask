package codes.fsk.ask.analytics;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

public final class AnalyticsEntities {
    private AnalyticsEntities() {}

    @Entity
    @Table(name = "profile_views")
    public static class ProfileView {
        @Id
        private UUID id;

        @Column(name = "profile_id", nullable = false)
        private UUID profileId;

        @Column(name = "viewer_hash", nullable = false, length = 64)
        private String viewerHash;

        @Column(name = "viewed_on", nullable = false)
        private LocalDate viewedOn;

        @Column(name = "created_at", nullable = false)
        private Instant createdAt;

        protected ProfileView() {}

        public ProfileView(UUID profileId, String viewerHash, LocalDate viewedOn) {
            this.id = UUID.randomUUID();
            this.profileId = profileId;
            this.viewerHash = viewerHash;
            this.viewedOn = viewedOn;
            this.createdAt = Instant.now();
        }

        public UUID getId() { return id; }
        public UUID getProfileId() { return profileId; }
    }

    @Entity
    @Table(name = "share_events")
    public static class ShareEvent {
        @Id
        private UUID id;

        @Column(name = "profile_id")
        private UUID profileId;

        @Column(name = "conversation_id")
        private UUID conversationId;

        @Column(name = "share_type", nullable = false, length = 40)
        private String shareType;

        @Column(length = 40)
        private String format;

        @Column(length = 40)
        private String theme;

        @Column(length = 40)
        private String channel;

        @Column(name = "created_at", nullable = false)
        private Instant createdAt;

        protected ShareEvent() {}

        public ShareEvent(UUID profileId, UUID conversationId, String shareType, String format, String theme, String channel) {
            this.id = UUID.randomUUID();
            this.profileId = profileId;
            this.conversationId = conversationId;
            this.shareType = shareType;
            this.format = format;
            this.theme = theme;
            this.channel = channel;
            this.createdAt = Instant.now();
        }

        public UUID getId() { return id; }
    }

    public static class UserActivityId implements Serializable {
        private UUID userId;
        private LocalDate activityOn;

        public UserActivityId() {}

        public UserActivityId(UUID userId, LocalDate activityOn) {
            this.userId = userId;
            this.activityOn = activityOn;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof UserActivityId that)) return false;
            return Objects.equals(userId, that.userId) && Objects.equals(activityOn, that.activityOn);
        }

        @Override
        public int hashCode() {
            return Objects.hash(userId, activityOn);
        }
    }

    @Entity
    @Table(name = "user_activity")
    @IdClass(UserActivityId.class)
    public static class UserActivity {
        @Id
        @Column(name = "user_id")
        private UUID userId;

        @Id
        @Column(name = "activity_on")
        private LocalDate activityOn;

        protected UserActivity() {}

        public UserActivity(UUID userId, LocalDate activityOn) {
            this.userId = userId;
            this.activityOn = activityOn;
        }

        public UUID getUserId() { return userId; }
        public LocalDate getActivityOn() { return activityOn; }
    }
}
