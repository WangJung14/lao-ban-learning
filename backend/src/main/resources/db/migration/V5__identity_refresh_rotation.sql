ALTER TABLE identity_sessions ADD COLUMN access_token_id uuid;
UPDATE identity_sessions SET access_token_id=id;
ALTER TABLE identity_sessions ALTER COLUMN access_token_id SET NOT NULL;
ALTER TABLE identity_sessions ADD CONSTRAINT identity_access_token_unique UNIQUE(access_token_id);
ALTER TABLE identity_sessions ADD COLUMN refresh_expires_at timestamptz;
-- Sessions created before refresh support are revoked, not silently extended.
UPDATE identity_sessions SET revoked_at=now() WHERE revoked_at IS NULL;
CREATE TABLE identity_refresh_tokens (
 token_hash varchar(64) PRIMARY KEY,
 session_id uuid NOT NULL REFERENCES identity_sessions(id),
 created_at timestamptz NOT NULL,
 consumed_at timestamptz
);
CREATE UNIQUE INDEX identity_one_refresh_per_session ON identity_refresh_tokens(session_id) WHERE consumed_at IS NULL;
