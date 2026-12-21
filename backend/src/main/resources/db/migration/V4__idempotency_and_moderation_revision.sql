ALTER TABLE messages
    ADD COLUMN moderation_revision BIGINT NOT NULL DEFAULT 0;

CREATE TABLE idempotency_records (
    idempotency_key       UUID         PRIMARY KEY,
    operation             VARCHAR(30)  NOT NULL,
    scope_id              UUID         NOT NULL,
    request_hash          VARCHAR(64)  NOT NULL,
    actor_type            VARCHAR(20)  NOT NULL,
    actor_id              UUID         NOT NULL,
    anonymous_session_id  UUID,
    session_token_cipher  VARCHAR(256),
    conversation_id       UUID,
    message_id            UUID,
    response_status       VARCHAR(20),
    response_message      VARCHAR(300),
    response_pending      BOOLEAN,
    created_at            TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_idempotency_operation CHECK (
        operation IN ('ANONYMOUS_SUBMISSION', 'ANONYMOUS_REPLY', 'OWNER_REPLY')
    ),
    CONSTRAINT ck_idempotency_actor CHECK (actor_type IN ('ANONYMOUS', 'USER')),
    CONSTRAINT fk_idempotency_conversation FOREIGN KEY (conversation_id)
        REFERENCES conversations (id) ON DELETE CASCADE,
    CONSTRAINT fk_idempotency_session FOREIGN KEY (anonymous_session_id)
        REFERENCES anonymous_sessions (id) ON DELETE CASCADE
);

CREATE INDEX idx_idempotency_records_created_at ON idempotency_records (created_at);
CREATE INDEX idx_idempotency_records_conversation ON idempotency_records (conversation_id);
CREATE INDEX idx_idempotency_records_session ON idempotency_records (anonymous_session_id);
