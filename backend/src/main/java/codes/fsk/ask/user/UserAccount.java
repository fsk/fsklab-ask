package codes.fsk.ask.user;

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
@Table(name = "users")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserAccount {

    @Id
    private UUID id;

    @Column(name = "google_subject", nullable = false, unique = true)
    private String googleSubject;

    @Column(length = 320)
    private String email;

    @Column(length = 120)
    private String name;

    @Column(name = "picture_url", length = 1000)
    private String pictureUrl;

    @Column(nullable = false, length = 20)
    private String role = "USER";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "last_active_at")
    private Instant lastActiveAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "password_hash", length = 100)
    private String passwordHash;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "session_version", nullable = false)
    private int sessionVersion;

    public UserAccount(String googleSubject, String email, String name, String pictureUrl) {
        Instant now = Instant.now();
        this.id = UUID.randomUUID();
        this.googleSubject = googleSubject;
        this.email = email;
        this.name = name;
        this.pictureUrl = pictureUrl;
        this.createdAt = now;
        this.updatedAt = now;
        this.lastActiveAt = now;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
        this.updatedAt = Instant.now();
    }

    public void markEmailVerified() {
        if (emailVerifiedAt == null) {
            emailVerifiedAt = Instant.now();
        }
        updatedAt = Instant.now();
    }

    public boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }

    public void invalidateSessions() {
        sessionVersion = sessionVersion + 1;
        updatedAt = Instant.now();
    }

    public boolean isAdmin() { return "ADMIN".equals(role); }
    public boolean isDeleted() { return deletedAt != null; }

    public void setRole(String role) {
        this.role = role;
        this.updatedAt = Instant.now();
    }

    public void updateGoogleProfile(String email, String name, String pictureUrl) {
        this.email = email;
        this.name = name;
        this.pictureUrl = pictureUrl;
        this.updatedAt = Instant.now();
    }

    public void touch() {
        this.lastActiveAt = Instant.now();
    }

    public void markDeleted() {
        Instant now = Instant.now();
        this.deletedAt = now;
        this.updatedAt = now;
        this.email = null;
        this.name = null;
        this.pictureUrl = null;
        this.googleSubject = "deleted:" + id;
        this.passwordHash = null;
        this.role = "USER";
    }
}
