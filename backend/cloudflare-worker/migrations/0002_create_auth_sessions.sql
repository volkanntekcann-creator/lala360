-- PR-E auth schema. Apply only after a separate explicit D1 migration approval.
CREATE TABLE IF NOT EXISTS auth_login_challenges (
  challenge_id TEXT PRIMARY KEY,
  nonce TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  consumed_at INTEGER
);

CREATE INDEX IF NOT EXISTS idx_auth_login_challenges_expiry
  ON auth_login_challenges (expires_at);

CREATE TABLE IF NOT EXISTS auth_refresh_tokens (
  token_hash TEXT PRIMARY KEY,
  family_id TEXT NOT NULL,
  user_id TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  revoked_at INTEGER,
  replaced_by_hash TEXT
);

CREATE INDEX IF NOT EXISTS idx_auth_refresh_tokens_family
  ON auth_refresh_tokens (family_id);

CREATE INDEX IF NOT EXISTS idx_auth_refresh_tokens_user
  ON auth_refresh_tokens (user_id);
