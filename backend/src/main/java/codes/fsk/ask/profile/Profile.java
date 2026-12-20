package codes.fsk.ask.profile;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "profiles")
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

    @Column(length = 200)
    private String biography;

    @Column(name = "question_prompt", nullable = false, length = 160)
    private String questionPrompt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Profile() {}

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

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getUsername() { return username; }
    public String getUsernameNormalized() { return usernameNormalized; }
    public String getDisplayName() { return displayName; }
    public String getAvatarUrl() { return avatarUrl; }
    public String getAvatarSource() { return avatarSource; }
    public String getBiography() { return biography; }
    public String getQuestionPrompt() { return questionPrompt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setUsername(String username) {
        this.username = username;
        this.usernameNormalized = username.toLowerCase(Locale.ROOT);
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

    public void setBiography(String biography) {
        this.biography = biography;
        this.updatedAt = Instant.now();
    }

    public void setQuestionPrompt(String questionPrompt) {
        this.questionPrompt = questionPrompt;
        this.updatedAt = Instant.now();
    }
}
