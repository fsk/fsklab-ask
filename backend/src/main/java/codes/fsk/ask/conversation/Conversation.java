package codes.fsk.ask.conversation;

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
@Table(name = "conversations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Conversation {

    public static final String PENDING = "PENDING";
    public static final String PUBLISHED = "PUBLISHED";
    public static final String HIDDEN = "HIDDEN";
    public static final String DELETED = "DELETED";

    @Id
    private UUID id;

    @Column(name = "profile_id", nullable = false)
    private UUID profileId;

    @Column(name = "anonymous_session_id", nullable = false)
    private UUID anonymousSessionId;

    @Column(nullable = false, length = 30)
    private String category;

    @Column(nullable = false, length = 20)
    private String status = PENDING;

    @Column(nullable = false)
    private boolean pinned;

    @Column(name = "pinned_at")
    private Instant pinnedAt;

    @Column(nullable = false)
    private boolean closed;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "closed_by", length = 20)
    private String closedBy;

    @Column(name = "owner_replied", nullable = false)
    private boolean ownerReplied;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "hidden_at")
    private Instant hiddenAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "last_activity_at", nullable = false)
    private Instant lastActivityAt;

    public Conversation(UUID profileId, UUID anonymousSessionId, String category) {
        Instant now = Instant.now();
        this.id = UUID.randomUUID();
        this.profileId = profileId;
        this.anonymousSessionId = anonymousSessionId;
        this.category = category;
        this.status = PENDING;
        this.createdAt = now;
        this.updatedAt = now;
        this.lastActivityAt = now;
    }

    public boolean isDeleted() { return DELETED.equals(status); }
    public boolean isHidden() { return HIDDEN.equals(status); }
    public boolean isPublished() { return PUBLISHED.equals(status); }

    public void setStatus(String status) {
        Instant now = Instant.now();
        this.status = status;
        this.updatedAt = now;
        if (PUBLISHED.equals(status) && publishedAt == null) {
            publishedAt = now;
        }
        if (HIDDEN.equals(status)) {
            hiddenAt = now;
            pinned = false;
            pinnedAt = null;
        } else {
            hiddenAt = null;
        }
        if (DELETED.equals(status)) {
            deletedAt = now;
            pinned = false;
            pinnedAt = null;
        }
    }

    public void setPinned(boolean pinned) {
        this.pinned = pinned;
        this.pinnedAt = pinned ? Instant.now() : null;
        this.updatedAt = Instant.now();
    }

    public void close(String by) {
        Instant now = Instant.now();
        this.closed = true;
        this.closedAt = now;
        this.closedBy = by;
        this.updatedAt = now;
    }

    public void reopen() {
        this.closed = false;
        this.closedAt = null;
        this.closedBy = null;
        this.updatedAt = Instant.now();
    }

    public void markOwnerReplied() {
        this.ownerReplied = true;
        this.updatedAt = Instant.now();
    }

    public void touchActivity() {
        Instant now = Instant.now();
        this.lastActivityAt = now;
        this.updatedAt = now;
    }
}
