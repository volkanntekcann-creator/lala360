import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";

const migrationUrl = new URL("../migrations/0004_memory_deletions.sql", import.meta.url);

test("deletion ledger stores only account-scoped memory identity and timestamp", async () => {
  const sql = (await readFile(migrationUrl, "utf8")).replace(/--.*$/gm, "").replace(/\s+/g, " ");
  assert.match(sql, /CREATE TABLE IF NOT EXISTS memory_deletions/);
  assert.match(sql, /user_id TEXT NOT NULL/);
  assert.match(sql, /memory_id TEXT NOT NULL/);
  assert.match(sql, /deleted_at TEXT NOT NULL/);
  assert.match(sql, /PRIMARY KEY \(user_id, memory_id\)/);
  assert.doesNotMatch(sql, /content|title|detail|FOREIGN KEY/i);
  assert.match(sql, /idx_memory_deletions_user_deleted/);
});

test("deletion ledger migration does not delete or truncate existing records", async () => {
  const sql = await readFile(migrationUrl, "utf8");
  assert.doesNotMatch(sql, /\bDELETE\s+FROM\b/i);
  assert.doesNotMatch(sql, /\bTRUNCATE\b/i);
  assert.doesNotMatch(sql, /\bDROP\s+TABLE\b/i);
});
