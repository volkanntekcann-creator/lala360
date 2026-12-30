import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";

const migrationUrl = new URL("../migrations/0003_upgrade_legacy_memories.sql", import.meta.url);

test("staging schema migration preserves rows and installs the authenticated composite key", async () => {
  const sql = await readFile(migrationUrl, "utf8");
  const normalized = sql.replace(/--.*$/gm, "").replace(/\s+/g, " ").trim();

  const renameAt = normalized.indexOf("ALTER TABLE memories RENAME TO memories_legacy_v1");
  const createAt = normalized.indexOf("CREATE TABLE memories");
  const copyAt = normalized.indexOf("INSERT INTO memories");
  const dropAt = normalized.indexOf("DROP TABLE memories_legacy_v1");
  const indexAt = normalized.indexOf("CREATE INDEX IF NOT EXISTS idx_memories_user_created");

  assert.ok(normalized.includes("DROP INDEX IF EXISTS idx_memories_user_created"), "legacy index must be dropped before table rename");
  assert.ok(renameAt >= 0, "legacy table must be renamed before replacement");
  assert.ok(createAt > renameAt, "new table must be created after preserving the legacy table");
  assert.ok(copyAt > createAt, "all legacy rows must be copied into the new table");
  assert.ok(dropAt > copyAt, "legacy table must be dropped only after the copy");
  assert.ok(indexAt > dropAt, "the named index must be recreated after dropping the legacy table");

  assert.match(normalized, /PRIMARY KEY \(user_id, id\)/);
  assert.match(normalized, /content TEXT NOT NULL CHECK \(length\(content\) BETWEEN 1 AND 10000\)/);
  assert.match(normalized, /type TEXT NOT NULL DEFAULT 'manual' CHECK \(length\(type\) BETWEEN 1 AND 64\)/);
  assert.match(normalized, /SELECT user_id, id, content, type, created_at, updated_at FROM memories_legacy_v1/);
});

test("migration does not contain destructive data-clearing statements", async () => {
  const sql = await readFile(migrationUrl, "utf8");
  assert.doesNotMatch(sql, /\bDELETE\s+FROM\b/i);
  assert.doesNotMatch(sql, /\bTRUNCATE\b/i);
});

const deletionMigrationUrl = new URL("../migrations/0004_memory_deletions.sql", import.meta.url);

test("permanent memory deletion migration adds an account-scoped deletion ledger", async () => {
  const sql = await readFile(deletionMigrationUrl, "utf8");
  assert.ok(sql.includes("CREATE TABLE IF NOT EXISTS memory_deletions"));
  assert.ok(sql.includes("user_id TEXT NOT NULL"));
  assert.ok(sql.includes("memory_id TEXT NOT NULL"));
  assert.ok(sql.includes("deleted_at TEXT NOT NULL"));
  assert.ok(sql.includes("PRIMARY KEY (user_id, memory_id)"));
  assert.equal(/FOREIGN KEY/i.test(sql), false, "deletion records must outlive the deleted memory row");
});

const vectorCleanupGuardMigrationUrl = new URL("../migrations/0009_guard_memory_tombstone_cleanup.sql", import.meta.url);

test("tombstone retention guard requires a completed exact vector cleanup job", async () => {
  const sql = await readFile(vectorCleanupGuardMigrationUrl, "utf8");
  assert.match(sql, /CREATE TRIGGER IF NOT EXISTS prevent_memory_tombstone_delete_before_vector_cleanup/i);
  assert.match(sql, /BEFORE DELETE ON memory_deletions/i);
  assert.match(sql, /CREATE TRIGGER IF NOT EXISTS prevent_incomplete_memory_vector_cleanup_delete/i);
  assert.match(sql, /BEFORE DELETE ON memory_vector_cleanup/i);
  assert.match(sql, /c\.user_id = OLD\.user_id/i);
  assert.match(sql, /c\.memory_id = OLD\.memory_id/i);
  assert.match(sql, /c\.status = 'completed'/i);
  assert.match(sql, /RAISE\(ABORT/i);
});


const orphanVectorMigrationUrl = new URL("../migrations/0010_versioned_vector_orphan_cleanup.sql", import.meta.url);

test("versioned vector migration adds an independent durable orphan cleanup queue", async () => {
  const sql = await readFile(orphanVectorMigrationUrl, "utf8");
  assert.match(sql, /ALTER TABLE memory_vector_sync ADD COLUMN vector_id TEXT/i);
  assert.match(sql, /CREATE TABLE IF NOT EXISTS memory_vector_orphan_cleanup/i);
  assert.match(sql, /vector_id TEXT NOT NULL UNIQUE/i);
  assert.match(sql, /CHECK \(status IN \('pending', 'processing', 'completed', 'failed'\)\)/i);
  assert.match(sql, /CREATE INDEX IF NOT EXISTS idx_memory_vector_orphan_cleanup_due/i);
  assert.match(sql, /CREATE TRIGGER IF NOT EXISTS prevent_incomplete_memory_vector_orphan_cleanup_delete/i);
  assert.doesNotMatch(sql, /FOREIGN KEY/i,
    "late indexing cleanup must survive after the memory tombstone is purged");
});
