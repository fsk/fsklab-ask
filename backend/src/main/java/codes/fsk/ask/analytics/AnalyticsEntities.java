package codes.fsk.ask.analytics;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

public final class AnalyticsEntities {
    private AnalyticsEntities() {}

    @Entity
    @Table(name = "profile_views")
    @Getter
    @NoArgsConstructor(access = AccessLevel.PROTECTED)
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

        public ProfileView(UUID profileId, String viewerHash, LocalDate viewedOn) {
            this.id = UUID.randomUUID();
            this.profileId = profileId;
            this.viewerHash = viewerHash;
            this.viewedOn = viewedOn;
            this.createdAt = Instant.now();
        }
    }

    @Entity
    @Table(name = "share_events")
    @Getter
    @NoArgsConstructor(access = AccessLevel.PROTECTED)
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
    }

    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class UserActivityId implements Serializable {
        private UUID userId;
        private LocalDate activityOn;
    }

    @Entity
    @Table(name = "user_activity")
    @IdClass(UserActivityId.class)
    @Getter
    @NoArgsConstructor(access = AccessLevel.PROTECTED)
    @AllArgsConstructor
    public static class UserActivity {
        @Id
        @Column(name = "user_id")
        private UUID userId;

        @Id
        @Column(name = "activity_on")
        private LocalDate activityOn;
    }
}
