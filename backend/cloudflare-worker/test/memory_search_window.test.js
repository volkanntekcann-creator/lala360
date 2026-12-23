import test from "node:test";
import assert from "node:assert/strict";
import { retrieveRelevantMemories } from "../src/memory_retrieval.js";

const SECRET = "synthetic-search-window-secret-at-least-32-bytes";

function makeRows(count) {
  return Array.from({ length: count }, (_, index) => ({
    id: `mem-${String(index + 1).padStart(5, "0")}`,
    user_id: "synthetic-user",
    content: JSON.stringify({ title: "Synthetic", detail: `Synthetic memory ${index + 1}` }),
    created_at: new Date(Date.UTC(2026, 0, 1, 0, 0, index)).toISOString(),
    updated_at: new Date(Date.UTC(2026, 0, 1, 0, 0, index)).toISOString(),
    type: "manual"
  }));
}

function harness(rows) {
  const sync = [];
  const AI = {
    async run(_model, input) {
      const texts = Array.isArray(input.text) ? input.text : [input.text];
      return { data: texts.map(text => {
        const vector = new Array(1024).fill(0);
        vector[0] = 1;
        vector[1] = text.length / 10000;
        return vector;
      }) };
    }
  };
  const DB = {
    prepare(sql) {
      let args = [];
      return {
        bind(...values) { args = values; return this; },
        async all() {
          if (sql.includes("FROM memories m") && sql.includes("ORDER BY m.updated_at DESC")) {
            const [owner, limit] = args;
            return { results: rows.filter(row => row.user_id === owner)
              .sort((a, b) => b.updated_at.localeCompare(a.updated_at)).slice(0, limit) };
          }
          if (sql.includes("FROM memory_vector_sync")) {
            const [owner] = args;
            return { results: sync.filter(row => row.user_id === owner) };
          }
          if (sql.includes("m.id IN (")) {
            const [owner, ...ids] = args;
            return { results: rows.filter(row => row.user_id === owner && ids.includes(row.id))
              .map(({ id, content, type, created_at, updated_at }) => ({ id, content, type, created_at, updated_at })) };
          }
          throw new Error("Unexpected D1 query: " + sql);
        },
        async run() {
          if (sql.startsWith("INSERT INTO memory_vector_sync")) {
            const [user_id, memory_id, content_hash, embedding_model, tenant_key, updated_at] = args;
            const existing = sync.find(row => row.user_id === user_id && row.memory_id === memory_id);
            if (existing) Object.assign(existing, { content_hash, embedding_model, tenant_key, updated_at });
            else sync.push({ user_id, memory_id, content_hash, embedding_model, tenant_key, updated_at });
            return { meta: { changes: 1 } };
          }
          throw new Error("Unexpected D1 write: " + sql);
        }
      };
    }
  };
  const MEMORY_INDEX = {
    async describe() { return { dimensions: 1024, metric: "cosine" }; },
    async upsert() { return { mutationId: "synthetic-upsert" }; },
    async deleteByIds() {},
    async query() {
      return { matches: [
        { score: 0.99, metadata: { memory_id: "mem-00002" } },
        { score: 0.90, metadata: { memory_id: "mem-00003" } }
      ] };
    }
  };
  return { env: { AI, DB, MEMORY_INDEX, LALA_SESSION_SECRET: SECRET } };
}

test("search excludes stale vectors that have fallen outside the active 500-row window", async () => {
  const rows = makeRows(501);
  const h = harness(rows);

  // First request indexes mem-00002 at the old edge of the 500-row window.
  const first = await retrieveRelevantMemories(h.env, "synthetic-user", "first synthetic query");
  assert.equal(first.status, "ok");
  assert.ok(first.memories.some(memory => memory.id === "mem-00002"));

  // A newer row moves mem-00002 to position 501; its old vector remains in Vectorize.
  rows.push({
    id: "mem-newest",
    user_id: "synthetic-user",
    content: JSON.stringify({ title: "Synthetic", detail: "Synthetic newest memory" }),
    created_at: "2027-01-01T00:00:00.000Z",
    updated_at: "2027-01-01T00:00:00.000Z",
    type: "manual"
  });

  const second = await retrieveRelevantMemories(h.env, "synthetic-user", "second synthetic query");
  assert.equal(second.status, "ok");
  assert.equal(second.trace.corpus_memory_count, 500);
  assert.equal(second.trace.corpus_truncated, true);
  assert.equal(second.memories.some(memory => memory.id === "mem-00002"), false);
  assert.ok(second.memories.some(memory => memory.id === "mem-00003"));
});
