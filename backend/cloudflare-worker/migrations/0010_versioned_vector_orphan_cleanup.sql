-- Persist cleanup work for vectors written by stale or superseded indexing operations.
-- This queue is deliberately independent of memory_deletions: an in-flight indexer
-- may finish after tombstone retention has removed the original deletion record.
ALTER TABLE memory_vector_sync ADD COLUMN vector_id TEXT;

CREATE TABLE IF NOT EXISTS memory_vector_orphan_cleanup (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id TEXT NOT NULL,
  memory_id TEXT NOT NULL,
  vector_id TEXT NOT NULL UNIQUE,
  status TEXT NOT NULL DEFAULT 'pending'
    CHECK (status IN ('pending', 'processing', 'completed', 'failed')),
  attempts INTEGER NOT NULL DEFAULT 0,
  next_attempt_at TEXT NOT NULL,
  lease_until TEXT,
  lease_token TEXT,
  last_error_code TEXT,
  created_at TEXT NOT NULL,
  completed_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_memory_vector_orphan_cleanup_due
  ON memory_vector_orphan_cleanup(status, next_attempt_at, lease_until);

CREATE INDEX IF NOT EXISTS idx_memory_vector_orphan_cleanup_user_status
  ON memory_vector_orphan_cleanup(user_id, status, created_at DESC);

CREATE TRIGGER IF NOT EXISTS prevent_incomplete_memory_vector_orphan_cleanup_delete
BEFORE DELETE ON memory_vector_orphan_cleanup
WHEN OLD.status <> 'completed'
BEGIN
  SELECT RAISE(ABORT, 'incomplete orphan vector cleanup job cannot be deleted');
END;
