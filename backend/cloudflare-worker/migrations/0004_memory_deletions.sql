-- Retain deletion identity after physically removing memory content.
-- The composite key isolates deletion markers by authenticated account.
CREATE TABLE IF NOT EXISTS memory_deletions (
  user_id TEXT NOT NULL,
  memory_id TEXT NOT NULL,
  deleted_at TEXT NOT NULL,
  PRIMARY KEY (user_id, memory_id)
);

CREATE INDEX IF NOT EXISTS idx_memory_deletions_user_deleted
  ON memory_deletions (user_id, deleted_at DESC);
