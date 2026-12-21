-- Kullanıcı adı kuralları: 1-30 karakter, en az bir ASCII harf.
ALTER TABLE profiles DROP CONSTRAINT ck_profiles_username_format;
ALTER TABLE profiles ADD CONSTRAINT ck_profiles_username_format
    CHECK (username ~ '^[A-Za-z0-9_]{1,30}$' AND username ~ '[A-Za-z]');

ALTER TABLE profiles
    ADD COLUMN avatar_object_key VARCHAR(500),
    ADD COLUMN avatar_storage VARCHAR(20),
    ADD COLUMN avatar_version UUID,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

-- Mevcut yerel profil fotoğrafları korunur ve uygulama uç noktası üzerinden sunulur.
UPDATE profiles
SET avatar_object_key = substring(avatar_url from length('/uploads/avatars/') + 1),
    avatar_storage = 'legacy',
    avatar_version = gen_random_uuid()
WHERE avatar_url LIKE '/uploads/avatars/%'
  AND substring(avatar_url from length('/uploads/avatars/') + 1) ~ '^[A-Za-z0-9._-]+$';

ALTER TABLE profiles ADD CONSTRAINT ck_profiles_avatar_storage
    CHECK (avatar_storage IS NULL OR avatar_storage IN ('legacy', 'filesystem', 'r2'));

CREATE TABLE storage_objects (
    id               UUID PRIMARY KEY,
    profile_id       UUID,
    object_key       VARCHAR(500) NOT NULL,
    storage_type     VARCHAR(20)  NOT NULL,
    status           VARCHAR(20)  NOT NULL,
    attempts         INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_storage_objects_key UNIQUE (storage_type, object_key),
    CONSTRAINT ck_storage_objects_status CHECK (status IN ('PENDING', 'ACTIVE', 'DELETE_PENDING', 'DELETING', 'DELETED')),
    CONSTRAINT ck_storage_objects_type CHECK (storage_type IN ('legacy', 'filesystem', 'r2'))
);

CREATE INDEX idx_storage_objects_cleanup ON storage_objects (status, next_attempt_at);
CREATE INDEX idx_storage_objects_profile ON storage_objects (profile_id);

INSERT INTO storage_objects (id, profile_id, object_key, storage_type, status, attempts, next_attempt_at, created_at, updated_at)
SELECT gen_random_uuid(), id, avatar_object_key, avatar_storage, 'ACTIVE', 0, now(), now(), now()
FROM profiles
WHERE avatar_object_key IS NOT NULL;
