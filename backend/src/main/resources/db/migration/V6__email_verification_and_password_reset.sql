-- Mevcut hesaplar doğrulanmış kabul edilir; mevcut kullanıcılar ve yöneticiler erişimini korur.
ALTER TABLE users
    ADD COLUMN email_verified_at TIMESTAMPTZ,
    ADD COLUMN session_version INTEGER NOT NULL DEFAULT 0;

UPDATE users
SET email_verified_at = created_at
WHERE deleted_at IS NULL;

-- Doğrulanmamış kayıtlar users tablosuna yazılmaz; e-posta adresini kalıcı olarak ayırmaz.
CREATE TABLE pending_registrations (
    id             UUID PRIMARY KEY,
    email          VARCHAR(320) NOT NULL,
    name           VARCHAR(120),
    password_hash  VARCHAR(100) NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL,
    expires_at     TIMESTAMPTZ  NOT NULL,
    completed_at   TIMESTAMPTZ
);

CREATE INDEX idx_pending_registrations_email ON pending_registrations (lower(email), created_at DESC);
CREATE INDEX idx_pending_registrations_expires_at ON pending_registrations (expires_at);

CREATE TABLE auth_tokens (
    id                       UUID PRIMARY KEY,
    user_id                  UUID,
    pending_registration_id  UUID,
    token_hash               CHAR(64)    NOT NULL,
    purpose                  VARCHAR(30) NOT NULL,
    created_at               TIMESTAMPTZ NOT NULL,
    expires_at               TIMESTAMPTZ NOT NULL,
    consumed_at              TIMESTAMPTZ,
    invalidated_at           TIMESTAMPTZ,
    CONSTRAINT uq_auth_tokens_hash UNIQUE (token_hash),
    CONSTRAINT fk_auth_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_auth_tokens_pending FOREIGN KEY (pending_registration_id)
        REFERENCES pending_registrations (id) ON DELETE CASCADE,
    CONSTRAINT ck_auth_tokens_purpose CHECK (purpose IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET')),
    CONSTRAINT ck_auth_tokens_owner CHECK (
        (purpose = 'EMAIL_VERIFICATION' AND pending_registration_id IS NOT NULL AND user_id IS NULL)
        OR (purpose = 'PASSWORD_RESET' AND user_id IS NOT NULL AND pending_registration_id IS NULL)
    )
);

CREATE INDEX idx_auth_tokens_user_purpose ON auth_tokens (user_id, purpose);
CREATE INDEX idx_auth_tokens_pending ON auth_tokens (pending_registration_id);
CREATE INDEX idx_auth_tokens_expires_at ON auth_tokens (expires_at);

-- Gönderim kuyruğu. İçerik gönderimden sonra silinir.
CREATE TABLE email_outbox (
    id              UUID PRIMARY KEY,
    purpose         VARCHAR(30)  NOT NULL,
    recipient       VARCHAR(320) NOT NULL,
    subject         VARCHAR(200),
    html_content    TEXT,
    text_content    TEXT,
    delivery_key    VARCHAR(100) NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    attempts        INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    sent_at         TIMESTAMPTZ,
    last_error      VARCHAR(100),
    CONSTRAINT uq_email_outbox_delivery_key UNIQUE (delivery_key),
    CONSTRAINT ck_email_outbox_purpose CHECK (purpose IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET')),
    CONSTRAINT ck_email_outbox_status CHECK (status IN ('PENDING', 'SENDING', 'SENT', 'FAILED', 'UNKNOWN', 'CAPTURED'))
);

CREATE INDEX idx_email_outbox_pending ON email_outbox (status, next_attempt_at);
CREATE INDEX idx_email_outbox_created_at ON email_outbox (created_at);

-- Günlük gönderim bütçesi. Uygulama yeniden başlasa da korunur.
CREATE TABLE email_quota_days (
    day                  DATE PRIMARY KEY,
    total_attempts       INTEGER NOT NULL DEFAULT 0,
    verification_attempts INTEGER NOT NULL DEFAULT 0,
    reset_attempts       INTEGER NOT NULL DEFAULT 0
);

-- E-posta ve IP bazlı istek sınırları kalıcı olarak tutulur.
CREATE TABLE email_request_events (
    id          UUID PRIMARY KEY,
    bucket      VARCHAR(40)  NOT NULL,
    subject_key CHAR(64)     NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_email_request_events_lookup ON email_request_events (bucket, subject_key, created_at);
CREATE INDEX idx_email_request_events_created_at ON email_request_events (created_at);
