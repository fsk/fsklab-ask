package codes.fsk.ask.profile;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "profiles")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Profile {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false, unique = true)
    private UUID userId;

    @Column(nullable = false, length = 30)
    private String username;

    @Column(name = "username_normalized", nullable = false, unique = true, length = 30)
    private String usernameNormalized;

    @Column(name = "display_name", nullable = false, length = 50)
    private String displayName;

    @Column(name = "avatar_url", length = 1000)
    private String avatarUrl;

    @Column(name = "avatar_source", nullable = false, length = 20)
    private String avatarSource = "NONE";

    @Column(name = "avatar_object_key", length = 500)
    private String avatarObjectKey;

    @Column(name = "avatar_storage", length = 20)
    private String avatarStorage;

    @Column(name = "avatar_version")
    private UUID avatarVersion;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(length = 200)
    private String biography;

    @Column(name = "question_prompt", nullable = false, length = 160)
    private String questionPrompt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Profile(UUID userId, String username, String displayName, String avatarUrl, String avatarSource,
                   String biography, String questionPrompt) {
        Instant now = Instant.now();
        this.id = UUID.randomUUID();
        this.userId = userId;
        setUsername(username);
        this.displayName = displayName;
        this.avatarUrl = avatarUrl;
        this.avatarSource = avatarSource;
        this.biography = biography;
        this.questionPrompt = questionPrompt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void setUsername(String username) {
        this.username = UsernamePolicy.normalize(username);
        this.usernameNormalized = this.username;
        this.updatedAt = Instant.now();
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
        this.updatedAt = Instant.now();
    }

    public void setAvatar(String avatarUrl, String source) {
        this.avatarUrl = avatarUrl;
        this.avatarSource = source;
        this.updatedAt = Instant.now();
    }

    public void setStoredAvatar(String objectKey, String storage, UUID avatarVersion) {
        this.avatarObjectKey = objectKey;
        this.avatarStorage = storage;
        this.avatarVersion = avatarVersion;
        if (objectKey == null) {
            this.avatarUrl = null;
            this.avatarSource = "NONE";
        } else {
            this.avatarSource = "UPLOAD";
            this.avatarUrl = "/api/avatars/" + id + "/" + avatarVersion;
        }
        this.updatedAt = Instant.now();
    }

    public String publicAvatarUrl() {
        if (avatarObjectKey != null && avatarVersion != null) {
            return "/api/avatars/" + id + "/" + avatarVersion;
        }
        return avatarUrl;
    }

    public void setBiography(String biography) {
        this.biography = biography;
        this.updatedAt = Instant.now();
    }

    public void setQuestionPrompt(String questionPrompt) {
        this.questionPrompt = questionPrompt;
        this.updatedAt = Instant.now();
    }
}
