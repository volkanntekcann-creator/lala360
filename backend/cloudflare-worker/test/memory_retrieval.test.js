import test from "node:test";
import assert from "node:assert/strict";
import { retrieveRelevantMemories } from "../src/memory_retrieval.js";

function fakeDb(rows) {
  const sync = [];
  return {
    sync,
    prepare(sql) {
      let args = [];
      return {
        bind(...values) { args = values; return this; },
        async all() {
          if (sql.includes("FROM memories m WHERE m.user_id = ?") && sql.includes("ORDER BY")) {
            const [userId, limit] = args;
            return { results: rows.filter(row => row.user_id === userId).slice(0, limit) };
          }
          if (sql.includes("FROM memory_vector_sync")) {
            const [userId] = args;
            return { results: sync.filter(row => row.user_id === userId) };
          }
          if (sql.includes("FROM memories m WHERE m.user_id = ? AND m.id IN")) {
            const [userId, ...ids] = args;
            return { results: rows.filter(row => row.user_id === userId && ids.includes(row.id)) };
          }
          throw new Error("Unexpected SQL: " + sql);
        },
        async run() {
          if (sql.startsWith("INSERT INTO memory_vector_sync")) {
            const [user_id, memory_id, content_hash, embedding_model, tenant_key, updated_at] = args;
            const existing = sync.find(row => row.user_id === user_id && row.memory_id === memory_id);
            if (existing) Object.assign(existing, { content_hash, embedding_model, tenant_key, updated_at });
            else sync.push({ user_id, memory_id, content_hash, embedding_model, tenant_key, updated_at });
            return { meta: { changes: 1 } };
          }
          throw new Error("Unexpected run SQL: " + sql);
        }
      };
    }
  };
}

function fakeAi() {
  return {
    async run(model, input) {
      assert.equal(model, "@cf/baai/bge-m3");
      const texts = Array.isArray(input.text) ? input.text : [input.text];
      return { data: texts.map(text => {
        const vector = new Array(1024).fill(0);
        vector[0] = text.toLowerCase().includes("mavi") ? 1 : 0.25;
        vector[1] = text.length / 1000;
        return vector;
      }) };
    }
  };
}

test("retrieval indexes user memories and returns only D1-owned matches", async () => {
  const db = fakeDb([
    { id: "a1", user_id: "user-a", content: JSON.stringify({ title: "Renk", detail: "En sevdiğim renk mavi" }), updated_at: "2026-12-20" },
    { id: "b1", user_id: "user-b", content: JSON.stringify({ title: "Renk", detail: "En sevdiğim renk kırmızı" }), updated_at: "2026-12-20" }
  ]);
  const upserts = [];
  const deletes = [];
  const queries = [];
  const env = {
    DB: db,
    LALA_SESSION_SECRET: "retrieval-test-secret-that-is-long-enough",
    AI: fakeAi(),
    MEMORY_INDEX: {
      async describe() { return { dimensions: 1024, metric: "cosine" }; },
      async upsert(vectors) { upserts.push(...vectors); return { mutationId: "m1" }; },
      async deleteByIds(ids) { deletes.push(...ids); return { mutationId: "d1" }; },
      async query(vector, options) {
        queries.push({ vector, options });
        return { matches: [
          { id: "vec-a1", score: 0.93, metadata: { memory_id: "a1" } },
          { id: "vec-b1", score: 0.99, metadata: { memory_id: "b1" } },
          { id: "vec-missing", score: 0.98, metadata: { memory_id: "not-owned" } }
        ] };
      }
    }
  };

  const result = await retrieveRelevantMemories(env, "user-a", "En sevdiğim renk ne?");
  assert.equal(result.status, "ok");
  assert.deepEqual(result.memories.map(item => item.id), ["a1"]);
  assert.equal(result.trace.retrieval_observed, true);
  assert.equal(result.trace.indexed_memory_count, 1);
  assert.equal(upserts.length, 1);
  assert.equal(upserts[0].metadata.user_key.length, 64);
  assert.equal(upserts[0].id.length, 64);
  assert.equal(upserts[0].metadata.memory_id, "a1");
  assert.deepEqual(queries[0].options.filter, { user_key: upserts[0].metadata.user_key });
  assert.equal(db.sync.length, 1);

  await retrieveRelevantMemories(env, "user-a", "En sevdiğim renk ne?");
  assert.equal(upserts.length, 1, "unchanged memories should not be re-embedded");

  env.LALA_SESSION_SECRET = "rotated-retrieval-test-secret-that-is-long";
  await retrieveRelevantMemories(env, "user-a", "En sevdiğim renk ne?");
  assert.equal(upserts.length, 2, "tenant-key rotation should trigger re-indexing");
  assert.equal(deletes.length, 1, "tenant-key rotation should remove the previous opaque vector");
});

test("retrieval fails closed when the vector index is not configured", async () => {
  const result = await retrieveRelevantMemories({ AI: fakeAi(), DB: fakeDb([]) }, "user-a", "soru");
  assert.equal(result.status, "not_configured");
  assert.equal(result.trace.retrieval_observed, false);
});

test("retrieval reports embedding and index failures without claiming success", async () => {
  const env = {
    DB: fakeDb([{ id: "a1", user_id: "user-a", content: "hafıza", updated_at: "2026-12-20" }]),
    LALA_SESSION_SECRET: "retrieval-test-secret-that-is-long-enough",
    AI: { async run() { throw new Error("embedding offline"); } },
    MEMORY_INDEX: {
      async describe() { return { dimensions: 1024, metric: "cosine" }; },
      async upsert() {},
      async query() { return { matches: [] }; }
    }
  };
  const result = await retrieveRelevantMemories(env, "user-a", "soru");
  assert.equal(result.status, "error");
  assert.equal(result.trace.retrieval_observed, false);
  assert.deepEqual(result.trace.retrieved_memory_ids, []);
});


test("freshly indexed memories are usable before Vectorize finishes publishing writes", async () => {
  const db = fakeDb([
    { id: "fresh-a", user_id: "user-a", content: JSON.stringify({ title: "Renk", detail: "Favori rengim mavi" }), updated_at: "2026-12-21" }
  ]);
  const env = {
    DB: db,
    LALA_SESSION_SECRET: "retrieval-test-secret-that-is-long-enough",
    AI: fakeAi(),
    MEMORY_INDEX: {
      async describe() { return { dimensions: 1024, metric: "cosine" }; },
      async upsert() { return { mutationId: "pending" }; },
      async query() { return { matches: [] }; }
    }
  };
  const result = await retrieveRelevantMemories(env, "user-a", "En sevdiğim renk ne?");
  assert.equal(result.status, "ok");
  assert.deepEqual(result.memories.map(memory => memory.id), ["fresh-a"]);
  assert.equal(result.trace.fresh_index_fallback_count, 1);
  assert.equal(result.trace.retrieval_observed, true);
});


test("retrieval refuses an index with incompatible dimensions or distance metric", async () => {
  const env = {
    DB: fakeDb([]),
    LALA_SESSION_SECRET: "retrieval-test-secret-that-is-long-enough",
    AI: fakeAi(),
    MEMORY_INDEX: {
      async describe() { return { dimensions: 768, metric: "cosine" }; },
      async upsert() {},
      async query() { return { matches: [] }; }
    }
  };
  const result = await retrieveRelevantMemories(env, "user-a", "soru");
  assert.equal(result.status, "error");
  assert.equal(result.trace.retrieval_observed, false);
});


test("retrieval indexes at most 500 active memories and reports corpus truncation", async () => {
  const rows = Array.from({ length: 501 }, (_, index) => ({
    id: `memory-${String(index + 1).padStart(3, "0")}`,
    user_id: "user-a",
    content: JSON.stringify({ title: "Sentetik kayıt", detail: `Sentetik hafıza ${index + 1}` }),
    updated_at: new Date(Date.UTC(2026, 11, 30, 0, index)).toISOString()
  }));
  const db = fakeDb(rows);
  const indexed = [];
  const env = {
    DB: db,
    LALA_SESSION_SECRET: "retrieval-test-secret-that-is-long-enough",
    AI: fakeAi(),
    MEMORY_INDEX: {
      async describe() { return { dimensions: 1024, metric: "cosine" }; },
      async upsert(vectors) { indexed.push(...vectors); return { mutationId: "bounded-index" }; },
      async deleteByIds() { return { mutationId: "unused" }; },
      async query() { return { matches: [] }; }
    }
  };

  const result = await retrieveRelevantMemories(env, "user-a", "Sentetik kayıt sorgusu");

  assert.equal(result.status, "ok");
  assert.equal(result.trace.corpus_memory_count, 500);
  assert.equal(result.trace.indexed_memory_count, 500);
  assert.equal(result.trace.corpus_truncated, true);
  assert.equal(indexed.length, 500);
  assert.equal(db.sync.length, 500);
  assert.equal(indexed.some(item => item.metadata.memory_id === "memory-501"), false);
});
