CREATE TABLE admin_login_rate_limit_buckets (
    bucket_type VARCHAR(16) NOT NULL,
    key_hash CHAR(64) NOT NULL,
    window_started_at TIMESTAMPTZ NOT NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    failure_count INTEGER NOT NULL DEFAULT 0,
    blocked_until TIMESTAMPTZ,
    expires_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_admin_login_rate_limit_buckets PRIMARY KEY (bucket_type, key_hash),
    CONSTRAINT ck_admin_login_rate_limit_bucket_type CHECK (bucket_type IN ('IP', 'EMAIL_IP')),
    CONSTRAINT ck_admin_login_rate_limit_key_hash CHECK (key_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_admin_login_rate_limit_counts CHECK (attempt_count >= 0 AND failure_count >= 0)
);

CREATE INDEX idx_admin_login_rate_limit_expires_at
    ON admin_login_rate_limit_buckets (expires_at);
