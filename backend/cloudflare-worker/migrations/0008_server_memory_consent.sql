-- Server-authoritative, user-scoped memory-transfer consent. Missing rows are disabled.
CREATE TABLE IF NOT EXISTS memory_consent (
  user_id TEXT PRIMARY KEY,
  enabled INTEGER NOT NULL DEFAULT 0 CHECK (enabled IN (0, 1)),
  consent_version TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS memory_consent_events (
  event_id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL,
  enabled INTEGER NOT NULL CHECK (enabled IN (0, 1)),
  consent_version TEXT NOT NULL,
  source TEXT NOT NULL CHECK (source IN ('android_app')),
  created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_memory_consent_events_user_created
  ON memory_consent_events(user_id, created_at DESC);
