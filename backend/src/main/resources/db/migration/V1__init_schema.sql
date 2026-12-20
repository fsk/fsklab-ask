-- Ask by FSK Lab: initial schema

CREATE TABLE users (
    id              UUID PRIMARY KEY,
    google_subject  VARCHAR(255) NOT NULL,
    email           VARCHAR(320),
    name            VARCHAR(120),
    picture_url     VARCHAR(1000),
    role            VARCHAR(20)  NOT NULL DEFAULT 'USER',
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    last_active_at  TIMESTAMPTZ,
    deleted_at      TIMESTAMPTZ,
    CONSTRAINT uq_users_google_subject UNIQUE (google_subject),
    CONSTRAINT ck_users_role CHECK (role IN ('USER', 'ADMIN'))
);

CREATE INDEX idx_users_email ON users (lower(email));
CREATE INDEX idx_users_last_active_at ON users (last_active_at);
CREATE INDEX idx_users_created_at ON users (created_at);

CREATE TABLE profiles (
    id                  UUID PRIMARY KEY,
    user_id             UUID         NOT NULL,
    username            VARCHAR(30)  NOT NULL,
    username_normalized VARCHAR(30)  NOT NULL,
    display_name        VARCHAR(50)  NOT NULL,
    avatar_url          VARCHAR(1000),
    avatar_source       VARCHAR(20)  NOT NULL DEFAULT 'NONE',
    biography           VARCHAR(200),
    question_prompt     VARCHAR(160) NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL,
    updated_at          TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_profiles_user UNIQUE (user_id),
    CONSTRAINT uq_profiles_username_normalized UNIQUE (username_normalized),
    CONSTRAINT fk_profiles_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT ck_profiles_username_format CHECK (username ~ '^[A-Za-z0-9_]{3,30}$'),
    CONSTRAINT ck_profiles_username_normalized CHECK (username_normalized = lower(username)),
    CONSTRAINT ck_profiles_avatar_source CHECK (avatar_source IN ('NONE', 'GOOGLE', 'UPLOAD'))
);

CREATE INDEX idx_profiles_display_name ON profiles (lower(display_name));

CREATE TABLE profile_settings (
    profile_id                  UUID PRIMARY KEY,
    visibility_mode             VARCHAR(30) NOT NULL DEFAULT 'MANUAL_APPROVAL',
    anonymous_messages_enabled  BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at                  TIMESTAMPTZ NOT NULL,
    updated_at                  TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_profile_settings_profile FOREIGN KEY (profile_id) REFERENCES profiles (id) ON DELETE CASCADE,
    CONSTRAINT ck_profile_settings_visibility CHECK (
        visibility_mode IN ('AUTOMATIC_PUBLICATION', 'MANUAL_APPROVAL', 'ANSWERED_ONLY')
    )
);

CREATE TABLE anonymous_sessions (
    id            UUID PRIMARY KEY,
    token_hash    CHAR(64)    NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    last_seen_at  TIMESTAMPTZ NOT NULL,
    expires_at    TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_anonymous_sessions_token_hash UNIQUE (token_hash)
);

CREATE INDEX idx_anonymous_sessions_expires_at ON anonymous_sessions (expires_at);
CREATE INDEX idx_anonymous_sessions_created_at ON anonymous_sessions (created_at);
CREATE INDEX idx_anonymous_sessions_last_seen_at ON anonymous_sessions (last_seen_at);

CREATE TABLE conversations (
    id                    UUID PRIMARY KEY,
    profile_id            UUID        NOT NULL,
    anonymous_session_id  UUID        NOT NULL,
    category              VARCHAR(30) NOT NULL,
    status                VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    pinned                BOOLEAN     NOT NULL DEFAULT FALSE,
    pinned_at             TIMESTAMPTZ,
    closed                BOOLEAN     NOT NULL DEFAULT FALSE,
    closed_at             TIMESTAMPTZ,
    closed_by             VARCHAR(20),
    owner_replied         BOOLEAN     NOT NULL DEFAULT FALSE,
    published_at          TIMESTAMPTZ,
    hidden_at             TIMESTAMPTZ,
    deleted_at            TIMESTAMPTZ,
    created_at            TIMESTAMPTZ NOT NULL,
    updated_at            TIMESTAMPTZ NOT NULL,
    last_activity_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_conversations_profile FOREIGN KEY (profile_id) REFERENCES profiles (id) ON DELETE CASCADE,
    CONSTRAINT fk_conversations_anonymous_session FOREIGN KEY (anonymous_session_id) REFERENCES anonymous_sessions (id),
    CONSTRAINT ck_conversations_category CHECK (category IN (
        'SORU', 'ITIRAF', 'ILK_IZLENIM', 'ELESTIRI', 'UC_KELIME', 'MEKTUP', 'SARKI_ONERISI', 'DIGER'
    )),
    CONSTRAINT ck_conversations_status CHECK (status IN ('PENDING', 'PUBLISHED', 'HIDDEN', 'DELETED')),
    CONSTRAINT ck_conversations_closed_by CHECK (closed_by IS NULL OR closed_by IN ('OWNER', 'ANONYMOUS', 'ADMIN'))
);

CREATE INDEX idx_conversations_profile_status_activity
    ON conversations (profile_id, status, pinned DESC, last_activity_at DESC, id DESC);
CREATE INDEX idx_conversations_profile_created ON conversations (profile_id, created_at DESC);
CREATE INDEX idx_conversations_session_activity ON conversations (anonymous_session_id, last_activity_at DESC);
CREATE INDEX idx_conversations_created_at ON conversations (created_at);
CREATE INDEX idx_conversations_status ON conversations (status);

CREATE TABLE messages (
    id                 UUID PRIMARY KEY,
    conversation_id    UUID        NOT NULL,
    sender_type        VARCHAR(20) NOT NULL,
    content            VARCHAR(2000) NOT NULL,
    moderation_status  VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    flagged            BOOLEAN     NOT NULL DEFAULT FALSE,
    position           INTEGER     NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL,
    updated_at         TIMESTAMPTZ NOT NULL,
    approved_at        TIMESTAMPTZ,
    CONSTRAINT fk_messages_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id) ON DELETE CASCADE,
    CONSTRAINT uq_messages_conversation_position UNIQUE (conversation_id, position),
    CONSTRAINT ck_messages_sender_type CHECK (sender_type IN ('ANONYMOUS', 'OWNER')),
    CONSTRAINT ck_messages_moderation_status CHECK (moderation_status IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT ck_messages_content_not_blank CHECK (length(btrim(content)) > 0),
    CONSTRAINT ck_messages_position CHECK (position >= 0)
);

CREATE INDEX idx_messages_conversation_position ON messages (conversation_id, position);
CREATE INDEX idx_messages_moderation_status ON messages (moderation_status);
CREATE INDEX idx_messages_created_at ON messages (created_at);
CREATE INDEX idx_messages_sender_created ON messages (sender_type, created_at);

CREATE TABLE blocked_senders (
    id                    UUID PRIMARY KEY,
    profile_id            UUID        NOT NULL,
    anonymous_session_id  UUID        NOT NULL,
    source_conversation_id UUID,
    created_at            TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_blocked_senders_profile FOREIGN KEY (profile_id) REFERENCES profiles (id) ON DELETE CASCADE,
    CONSTRAINT fk_blocked_senders_session FOREIGN KEY (anonymous_session_id) REFERENCES anonymous_sessions (id) ON DELETE CASCADE,
    CONSTRAINT fk_blocked_senders_conversation FOREIGN KEY (source_conversation_id) REFERENCES conversations (id) ON DELETE SET NULL,
    CONSTRAINT uq_blocked_senders_profile_session UNIQUE (profile_id, anonymous_session_id)
);

CREATE INDEX idx_blocked_senders_session ON blocked_senders (anonymous_session_id);

CREATE TABLE reports (
    id               UUID PRIMARY KEY,
    conversation_id  UUID         NOT NULL,
    message_id       UUID,
    reason           VARCHAR(40)  NOT NULL,
    details          VARCHAR(500),
    reporter_type    VARCHAR(20)  NOT NULL,
    status           VARCHAR(20)  NOT NULL DEFAULT 'OPEN',
    resolution_note  VARCHAR(500),
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL,
    resolved_at      TIMESTAMPTZ,
    CONSTRAINT fk_reports_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id) ON DELETE CASCADE,
    CONSTRAINT fk_reports_message FOREIGN KEY (message_id) REFERENCES messages (id) ON DELETE SET NULL,
    CONSTRAINT ck_reports_reason CHECK (reason IN (
        'SPAM', 'HARASSMENT', 'HATE', 'SEXUAL', 'PERSONAL_INFO', 'VIOLENCE', 'OTHER'
    )),
    CONSTRAINT ck_reports_reporter_type CHECK (reporter_type IN ('VISITOR', 'OWNER', 'ANONYMOUS_SENDER', 'USER')),
    CONSTRAINT ck_reports_status CHECK (status IN ('OPEN', 'RESOLVED', 'DISMISSED'))
);

CREATE INDEX idx_reports_status_created ON reports (status, created_at DESC);
CREATE INDEX idx_reports_conversation ON reports (conversation_id);

CREATE TABLE notifications (
    id               UUID PRIMARY KEY,
    user_id          UUID        NOT NULL,
    type             VARCHAR(40) NOT NULL,
    conversation_id  UUID,
    created_at       TIMESTAMPTZ NOT NULL,
    read_at          TIMESTAMPTZ,
    CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_notifications_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id) ON DELETE CASCADE,
    CONSTRAINT ck_notifications_type CHECK (type IN ('NEW_CONVERSATION', 'ANONYMOUS_REPLY', 'REPORT_RECEIVED'))
);

CREATE INDEX idx_notifications_user_created ON notifications (user_id, created_at DESC);
CREATE INDEX idx_notifications_user_unread ON notifications (user_id) WHERE read_at IS NULL;

CREATE TABLE profile_views (
    id               UUID PRIMARY KEY,
    profile_id       UUID        NOT NULL,
    viewer_hash      CHAR(64)    NOT NULL,
    viewed_on        DATE        NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_profile_views_profile FOREIGN KEY (profile_id) REFERENCES profiles (id) ON DELETE CASCADE,
    CONSTRAINT uq_profile_views_daily UNIQUE (profile_id, viewer_hash, viewed_on)
);

CREATE INDEX idx_profile_views_profile_created ON profile_views (profile_id, created_at);
CREATE INDEX idx_profile_views_created_at ON profile_views (created_at);

CREATE TABLE share_events (
    id               UUID PRIMARY KEY,
    profile_id       UUID,
    conversation_id  UUID,
    share_type       VARCHAR(40) NOT NULL,
    format           VARCHAR(40),
    theme            VARCHAR(40),
    channel          VARCHAR(40),
    created_at       TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_share_events_profile FOREIGN KEY (profile_id) REFERENCES profiles (id) ON DELETE CASCADE,
    CONSTRAINT fk_share_events_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id) ON DELETE SET NULL,
    CONSTRAINT ck_share_events_type CHECK (share_type IN (
        'PROFILE_INVITATION', 'QUESTION', 'QUESTION_ANSWER', 'SELECTED_MESSAGES', 'CONVERSATION'
    ))
);

CREATE INDEX idx_share_events_profile_created ON share_events (profile_id, created_at);
CREATE INDEX idx_share_events_created_at ON share_events (created_at);

CREATE TABLE user_activity (
    user_id      UUID NOT NULL,
    activity_on  DATE NOT NULL,
    PRIMARY KEY (user_id, activity_on),
    CONSTRAINT fk_user_activity_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX idx_user_activity_day ON user_activity (activity_on);
