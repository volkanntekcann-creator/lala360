-- Prevent deletion of a tombstone until its exact Vectorize cleanup has completed.
-- Migration 0007 uses ON DELETE CASCADE for the queue; without this guard a
-- tombstone retention job could silently cascade-delete a pending/failed cleanup job.
CREATE TRIGGER IF NOT EXISTS prevent_memory_tombstone_delete_before_vector_cleanup
BEFORE DELETE ON memory_deletions
WHEN NOT EXISTS (
  SELECT 1
  FROM memory_vector_cleanup c
  WHERE c.user_id = OLD.user_id
    AND c.memory_id = OLD.memory_id
    AND c.status = 'completed'
)
BEGIN
  SELECT RAISE(ABORT, 'memory vector cleanup must complete before tombstone deletion');
END;

-- Also prevent direct deletion of an unfinished queue row. Completed rows may
-- be removed only as part of a safe tombstone-retention cleanup.
CREATE TRIGGER IF NOT EXISTS prevent_incomplete_memory_vector_cleanup_delete
BEFORE DELETE ON memory_vector_cleanup
WHEN OLD.status <> 'completed'
BEGIN
  SELECT RAISE(ABORT, 'incomplete memory vector cleanup job cannot be deleted');
END;
