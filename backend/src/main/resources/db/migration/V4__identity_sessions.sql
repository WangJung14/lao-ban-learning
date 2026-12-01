CREATE TABLE identity_sessions (
 id uuid PRIMARY KEY,
 user_id uuid NOT NULL REFERENCES identity_users(id),
 created_at timestamptz NOT NULL,
 access_expires_at timestamptz NOT NULL,
 revoked_at timestamptz
);
CREATE INDEX identity_sessions_user ON identity_sessions(user_id);
