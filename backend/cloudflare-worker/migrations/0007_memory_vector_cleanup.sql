CREATE TABLE IF NOT EXISTS memory_vector_cleanup (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id TEXT NOT NULL,
  memory_id TEXT NOT NULL,
  vector_id TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'pending'
    CHECK (status IN ('pending', 'processing', 'completed', 'failed')),
  attempts INTEGER NOT NULL DEFAULT 0,
  next_attempt_at TEXT NOT NULL,
  lease_until TEXT,
  lease_token TEXT,
  last_error_code TEXT,
  created_at TEXT NOT NULL,
  completed_at TEXT,
  UNIQUE(user_id, memory_id),
  FOREIGN KEY (user_id, memory_id)
    REFERENCES memory_deletions(user_id, memory_id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_memory_vector_cleanup_due
  ON memory_vector_cleanup(status, next_attempt_at, lease_until);

CREATE INDEX IF NOT EXISTS idx_memory_vector_cleanup_user_status
  ON memory_vector_cleanup(user_id, status, created_at DESC);

CREATE UNIQUE INDEX IF NOT EXISTS idx_memory_vector_cleanup_vector_id
  ON memory_vector_cleanup(vector_id);
