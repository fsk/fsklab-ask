package codes.fsk.ask.profile;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "profile_settings")
public class ProfileSettings {

    public static final String AUTOMATIC_PUBLICATION = "AUTOMATIC_PUBLICATION";
    public static final String MANUAL_APPROVAL = "MANUAL_APPROVAL";
    public static final String ANSWERED_ONLY = "ANSWERED_ONLY";

    @Id
    @Column(name = "profile_id")
    private UUID profileId;

    @Column(name = "visibility_mode", nullable = false, length = 30)
    private String visibilityMode = MANUAL_APPROVAL;

    @Column(name = "anonymous_messages_enabled", nullable = false)
    private boolean anonymousMessagesEnabled = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ProfileSettings() {}

    public ProfileSettings(UUID profileId) {
        Instant now = Instant.now();
        this.profileId = profileId;
        this.visibilityMode = MANUAL_APPROVAL;
        this.anonymousMessagesEnabled = true;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getProfileId() { return profileId; }
    public String getVisibilityMode() { return visibilityMode; }
    public boolean isAnonymousMessagesEnabled() { return anonymousMessagesEnabled; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void update(String visibilityMode, boolean anonymousMessagesEnabled) {
        this.visibilityMode = visibilityMode;
        this.anonymousMessagesEnabled = anonymousMessagesEnabled;
        this.updatedAt = Instant.now();
    }

    public boolean autoApprovesMessages() {
        return AUTOMATIC_PUBLICATION.equals(visibilityMode) || ANSWERED_ONLY.equals(visibilityMode);
    }
}
