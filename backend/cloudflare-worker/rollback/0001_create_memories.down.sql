-- DESTRUCTIVE rollback for 0001_create_memories.sql.
-- Drops all memory rows. Use only on an empty staging database or after a verified backup
-- and separate explicit approval. Never run against production as a routine rollback.
DROP INDEX IF EXISTS idx_memories_user_created;
DROP TABLE IF EXISTS memories;
