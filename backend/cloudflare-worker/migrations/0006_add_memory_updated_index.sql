-- Support the per-user updated_at ordering used by memory vector synchronization.
CREATE INDEX IF NOT EXISTS idx_memories_user_updated
  ON memories (user_id, updated_at DESC);
