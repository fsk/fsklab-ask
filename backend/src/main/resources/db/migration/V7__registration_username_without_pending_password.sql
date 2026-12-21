-- Bekleyen kayıtlar artık şifre saklamaz. Şifre, doğrulama sırasında e-posta sahibi tarafından belirlenir.
ALTER TABLE pending_registrations
    ADD COLUMN username VARCHAR(30);

ALTER TABLE pending_registrations
    ALTER COLUMN password_hash DROP NOT NULL;

UPDATE pending_registrations
SET password_hash = NULL;

ALTER TABLE pending_registrations
    DROP COLUMN password_hash;

ALTER TABLE pending_registrations
    ADD CONSTRAINT ck_pending_registrations_username
    CHECK (username IS NULL OR (username ~ '^[A-Za-z0-9_]{1,30}$' AND username ~ '[A-Za-z]'));
