ALTER TABLE anonymous_sessions ALTER COLUMN token_hash TYPE VARCHAR(64);
ALTER TABLE profile_views ALTER COLUMN viewer_hash TYPE VARCHAR(64);
