CREATE TABLE identity_action_grants (
 token_hash varchar(64) PRIMARY KEY,
 user_id uuid NOT NULL REFERENCES identity_users(id),
 purpose varchar(30) NOT NULL CHECK(purpose IN ('PASSWORD_RESET','PASSWORD_CHANGE','ACCOUNT_DELETION')),
 session_id uuid REFERENCES identity_sessions(id),
 created_at timestamptz NOT NULL,
 expires_at timestamptz NOT NULL,
 consumed_at timestamptz,
 invalidated_at timestamptz
);
CREATE INDEX identity_action_grants_user ON identity_action_grants(user_id,purpose);
ALTER TABLE identity_otp_challenges ADD COLUMN session_id uuid REFERENCES identity_sessions(id);
