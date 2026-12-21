CREATE TABLE IF NOT EXISTS memory_vector_sync (
  user_id TEXT NOT NULL,
  memory_id TEXT NOT NULL,
  content_hash TEXT NOT NULL,
  embedding_model TEXT NOT NULL,
  tenant_key TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  PRIMARY KEY (user_id, memory_id)
);

CREATE INDEX IF NOT EXISTS idx_memory_vector_sync_user
  ON memory_vector_sync (user_id, updated_at DESC);
