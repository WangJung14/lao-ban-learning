-- Keep existing verified accounts and their IDs. Their profile may be filled later.
ALTER TABLE identity_users ADD COLUMN username varchar(32);
ALTER TABLE identity_users ADD COLUMN full_name varchar(100);
ALTER TABLE identity_users ADD CONSTRAINT identity_username_format
 CHECK (username IS NULL OR username ~ '^[a-z0-9_]{3,32}$');
ALTER TABLE identity_users ADD CONSTRAINT identity_profile_pair
 CHECK ((username IS NULL) = (full_name IS NULL));
ALTER TABLE identity_users ADD CONSTRAINT identity_full_name_nonblank
 CHECK (full_name IS NULL OR length(btrim(full_name)) > 0);
CREATE UNIQUE INDEX identity_username_unique ON identity_users(username) WHERE username IS NOT NULL;

-- Pending details are not active credentials or reserved usernames.
CREATE TABLE identity_pending_registrations (
 user_id uuid PRIMARY KEY REFERENCES identity_users(id),
 username varchar(32) NOT NULL CHECK (username ~ '^[a-z0-9_]{3,32}$'),
 full_name varchar(100) NOT NULL CHECK (length(btrim(full_name)) > 0),
 password_hash varchar(255) NOT NULL,
 token_hash varchar(64) NOT NULL,
 expires_at timestamptz NOT NULL
);
-- Prior email-only signup OTPs cannot complete the new registration contract.
UPDATE identity_otp_challenges c SET invalidated_at=now()
FROM identity_users u WHERE c.user_id=u.id AND u.status='PENDING_VERIFICATION'
 AND c.purpose='EMAIL_VERIFICATION' AND c.consumed_at IS NULL AND c.invalidated_at IS NULL;
