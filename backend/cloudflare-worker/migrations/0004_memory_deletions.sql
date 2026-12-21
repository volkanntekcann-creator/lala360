-- Keep deletion identity after the memory content is physically removed.
-- The composite key prevents one account's deletion marker from affecting another account.
CREATE TABLE IF NOT EXISTS memory_deletions (
  user_id TEXT NOT NULL,
  memory_id TEXT NOT NULL,
  deleted_at TEXT NOT NULL,
  PRIMARY KEY (user_id, memory_id)
);

CREATE INDEX IF NOT EXISTS idx_memory_deletions_user_deleted
ON memory_deletions(user_id, deleted_at DESC);
