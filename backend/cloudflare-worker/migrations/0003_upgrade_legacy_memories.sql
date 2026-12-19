-- Upgrade the early staging memories table to the authenticated API schema.
-- Preserve every existing row while changing the primary key from id to (user_id, id).
-- Safe for the currently verified empty staging table; also copies compatible rows if present.

-- The legacy table may already own this index name after the table rename.
-- Drop it first so the replacement table can recreate the index reliably.
DROP INDEX IF EXISTS idx_memories_user_created;

ALTER TABLE memories RENAME TO memories_legacy_v1;

CREATE TABLE memories (
  user_id TEXT NOT NULL,
  id TEXT NOT NULL,
  content TEXT NOT NULL CHECK (length(content) BETWEEN 1 AND 10000),
  type TEXT NOT NULL DEFAULT 'manual' CHECK (length(type) BETWEEN 1 AND 64),
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  PRIMARY KEY (user_id, id)
);

INSERT INTO memories (user_id, id, content, type, created_at, updated_at)
SELECT user_id, id, content, type, created_at, updated_at
FROM memories_legacy_v1;

DROP TABLE memories_legacy_v1;

CREATE INDEX IF NOT EXISTS idx_memories_user_created
  ON memories (user_id, created_at DESC);
