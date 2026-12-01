CREATE TABLE identity_users (
 id uuid PRIMARY KEY,
 email varchar(254) NOT NULL UNIQUE CHECK (email=lower(email)),
 password_hash varchar(255),
 role varchar(20) NOT NULL DEFAULT 'USER' CHECK (role IN ('USER','ADMIN')),
 status varchar(30) NOT NULL CHECK (status IN ('PENDING_VERIFICATION','ACTIVE','SUSPENDED','DELETED')),
 email_verified_at timestamptz,
 created_at timestamptz NOT NULL DEFAULT now(),
 updated_at timestamptz NOT NULL DEFAULT now(),
 deleted_at timestamptz,
 CHECK ((status='DELETED')=(deleted_at IS NOT NULL)),
 CHECK (status NOT IN ('ACTIVE','SUSPENDED') OR (password_hash IS NOT NULL AND email_verified_at IS NOT NULL))
);
CREATE TABLE identity_otp_challenges (
 id uuid PRIMARY KEY,
 user_id uuid NOT NULL REFERENCES identity_users(id),
 purpose varchar(30) NOT NULL CHECK (purpose IN ('EMAIL_VERIFICATION','PASSWORD_RESET','PASSWORD_CHANGE','ACCOUNT_DELETION')),
 otp_hash varchar(64) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 expires_at timestamptz NOT NULL,
 failed_attempts integer NOT NULL DEFAULT 0 CHECK (failed_attempts BETWEEN 0 AND 5),
 consumed_at timestamptz,
 invalidated_at timestamptz
);
CREATE UNIQUE INDEX identity_one_live_otp ON identity_otp_challenges(user_id,purpose)
 WHERE consumed_at IS NULL AND invalidated_at IS NULL;
CREATE INDEX identity_otp_history ON identity_otp_challenges(user_id,purpose,created_at);
CREATE TABLE identity_rate_windows (
 scope varchar(30) NOT NULL,
 subject_hash varchar(64) NOT NULL,
 window_start timestamptz NOT NULL,
 attempts integer NOT NULL CHECK(attempts > 0),
 PRIMARY KEY(scope,subject_hash,window_start)
);
