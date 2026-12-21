-- Yöneticiye gönderilen günlük özet ve kota uyarısı.
ALTER TABLE email_outbox
    DROP CONSTRAINT ck_email_outbox_purpose;

ALTER TABLE email_outbox
    ADD CONSTRAINT ck_email_outbox_purpose
    CHECK (purpose IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET', 'DAILY_EMAIL_REPORT', 'QUOTA_WARNING'));

-- Gönderimden sonra alıcı adresi silindiği için farklı kişileri saymak amacıyla anahtarlı özet saklanır.
ALTER TABLE email_outbox
    ADD COLUMN recipient_hash CHAR(64);

CREATE INDEX idx_email_outbox_purpose_status_sent_at ON email_outbox (purpose, status, sent_at);

ALTER TABLE email_quota_days
    ADD COLUMN notification_attempts INTEGER NOT NULL DEFAULT 0;
