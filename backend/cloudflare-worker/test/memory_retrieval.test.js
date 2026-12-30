import test from "node:test";
import assert from "node:assert/strict";
import { retrieveRelevantMemories } from "../src/memory_retrieval.js";

function fakeDb(rows) {
  const sync = [];
  const tombstones = new Set();
  const orphanJobs = [];
  const enqueueOrphan = (user_id, memory_id, vector_id, now) => {
    const existing = orphanJobs.find(job => job.vector_id === vector_id);
    if (existing) Object.assign(existing, { status: "pending", attempts: 0, next_attempt_at: now, lease_until: null, lease_token: null, completed_at: null });
    else orphanJobs.push({ user_id, memory_id, vector_id, status: "pending", attempts: 0, next_attempt_at: now });
  };
  return {
    sync, tombstones, orphanJobs, rows,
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
        async first() {
          if (sql.startsWith("SELECT vector_id FROM memory_vector_sync")) {
            const [userId, memoryId] = args;
            return sync.find(row => row.user_id === userId && row.memory_id === memoryId) || null;
          }
          throw new Error("Unexpected first SQL: " + sql);
        },
        async run() {
          if (sql.startsWith("INSERT INTO memory_vector_sync")) {
            const [user_id, memory_id, content_hash, embedding_model, tenant_key, vector_id, updated_at,
              checkUser, checkId, checkContent, tombstoneUser, tombstoneId] = args;
            const active = rows.find(row => row.user_id === checkUser && row.id === checkId && row.content === checkContent);
            if (!active || tombstones.has(tombstoneUser + ":" + tombstoneId)) return { meta: { changes: 0 } };
            const existing = sync.find(row => row.user_id === user_id && row.memory_id === memory_id);
            if (existing) Object.assign(existing, { content_hash, embedding_model, tenant_key, vector_id, updated_at });
            else sync.push({ user_id, memory_id, content_hash, embedding_model, tenant_key, vector_id, updated_at });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("INSERT INTO memory_vector_orphan_cleanup")) {
            if (sql.includes("SELECT ?, ?, ?, 'pending'")) {
              const [user_id, memory_id, vector_id, next_attempt_at, created_at,
                checkUser, checkId, checkContent, tombstoneUser, tombstoneId] = args;
              const active = rows.find(row => row.user_id === checkUser && row.id === checkId && row.content === checkContent);
              if (active && !tombstones.has(tombstoneUser + ":" + tombstoneId)) return { meta: { changes: 0 } };
              enqueueOrphan(user_id, memory_id, vector_id, next_attempt_at);
              return { meta: { changes: 1 } };
            }
            const [user_id, memory_id, vector_id, next_attempt_at] = args;
            enqueueOrphan(user_id, memory_id, vector_id, next_attempt_at);
            return { meta: { changes: 1 } };
          }
          throw new Error("Unexpected run SQL: " + sql);
        }
      };
    },
    async batch(statements) {
      const results = [];
      for (const statement of statements) results.push(await statement.run());
      return results;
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
          { id: upserts[0]?.id || "vec-a1", score: 0.93, metadata: { memory_id: "a1" } },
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
  assert.equal(deletes.length, 0, "superseded vectors are queued for durable cleanup rather than deleted inline");
  assert.equal(db.orphanJobs.length, 1, "tenant-key rotation should queue the previous opaque vector");
  assert.equal(db.orphanJobs[0].status, "pending");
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


test("late Vectorize upsert after deletion re-arms orphan cleanup even after tombstone cleanup", async () => {
  const row = {
    id: "race-memory", user_id: "user-a",
    content: JSON.stringify({ title: "Not", detail: "Silinecek hafıza" }),
    updated_at: "2026-12-21"
  };
  const db = fakeDb([row]);
  let finishUpsert;
  let upsertStarted;
  const started = new Promise(resolve => { upsertStarted = resolve; });
  const finish = new Promise(resolve => { finishUpsert = resolve; });
  const vectorPresent = new Set();
  const env = {
    DB: db,
    LALA_SESSION_SECRET: "retrieval-test-secret-that-is-long-enough",
    AI: fakeAi(),
    MEMORY_INDEX: {
      async describe() { return { dimensions: 1024, metric: "cosine" }; },
      async upsert(vectors) {
        for (const vector of vectors) {
          db.orphanJobs.push({
            user_id: "user-a", memory_id: "race-memory", vector_id: vector.id,
            status: "completed", attempts: 0, next_attempt_at: "2026-12-21T00:00:00.000Z"
          });
        }
        upsertStarted();
        await finish;
        for (const vector of vectors) vectorPresent.add(vector.id);
      },
      async deleteByIds(ids) { for (const id of ids) vectorPresent.delete(id); },
      async query() { return { matches: [] }; }
    }
  };

  const retrieval = retrieveRelevantMemories(env, "user-a", "Silinen hafıza neydi?");
  await started;

  // Model the DELETE request and cleanup worker winning before the delayed
  // indexing request completes its D1 reconciliation.
  db.rows.splice(0, 1);
  db.tombstones.add("user-a:race-memory");
  vectorPresent.clear();
  // Model retention purging the tombstone after the earlier cleanup completed.
  db.tombstones.delete("user-a:race-memory");
  finishUpsert();

  const result = await retrieval;
  assert.equal(result.status, "ok");
  assert.deepEqual(result.memories, []);
  assert.equal(db.tombstones.size, 0, "the tombstone was already purged by retention");
  assert.equal(db.sync.length, 0, "a deleted memory must not receive a sync-success row");
  assert.equal(vectorPresent.size, 1, "the delayed upsert has completed after the earlier delete");
  assert.equal(db.orphanJobs.length, 1, "the versioned vector must have a durable cleanup job");
  assert.equal(db.orphanJobs[0].status, "pending", "completed cleanup must be re-armed after the late upsert");
  assert.equal(db.orphanJobs[0].vector_id, [...vectorPresent][0]);
});


test("delayed old generation cannot overwrite a reused memory ID with new content", async () => {
  const oldContent = JSON.stringify({ title: "Eski", detail: "Eski sentetik içerik" });
  const newContent = JSON.stringify({ title: "Yeni", detail: "Yeni sentetik içerik" });
  const db = fakeDb([{
    id: "reused-memory", user_id: "user-a", content: oldContent, updated_at: "2026-12-21"
  }]);
  let finishOldUpsert;
  let signalOldUpsert;
  const oldStarted = new Promise(resolve => { signalOldUpsert = resolve; });
  const finish = new Promise(resolve => { finishOldUpsert = resolve; });
  const upsertedIds = [];
  let upsertCalls = 0;
  const env = {
    DB: db,
    LALA_SESSION_SECRET: "retrieval-test-secret-that-is-long-enough",
    AI: fakeAi(),
    MEMORY_INDEX: {
      async describe() { return { dimensions: 1024, metric: "cosine" }; },
      async upsert(vectors) {
        upsertCalls += 1;
        upsertedIds.push(...vectors.map(vector => vector.id));
        if (upsertCalls === 1) {
          signalOldUpsert();
          await finish;
        }
      },
      async deleteByIds() {},
      async query() { return { matches: [] }; }
    }
  };

  const oldRetrieval = retrieveRelevantMemories(env, "user-a", "Eski içerik?");
  await oldStarted;

  // Tombstone retention has already passed and the same memory ID now belongs
  // to a different content generation.
  db.rows[0].content = newContent;
  finishOldUpsert();
  const oldResult = await oldRetrieval;
  assert.equal(oldResult.status, "ok");
  assert.equal(db.sync.length, 0, "stale old content must not become the active sync pointer");
  assert.equal(db.orphanJobs.length, 1);
  assert.equal(db.orphanJobs[0].vector_id, upsertedIds[0]);
  assert.equal(db.orphanJobs[0].status, "pending");

  const newResult = await retrieveRelevantMemories(env, "user-a", "Yeni içerik?");
  assert.equal(newResult.status, "ok");
  assert.equal(db.sync.length, 1);
  assert.notEqual(upsertedIds[0], upsertedIds[1],
    "different content generations must have different Vectorize IDs");
  assert.equal(db.sync[0].vector_id, upsertedIds[1],
    "the active sync pointer must reference only the current content generation");
});


test("retrieval ignores stale vector generations for a reused memory ID", async () => {
  const db = fakeDb([{
    id: "versioned-memory", user_id: "user-a",
    content: JSON.stringify({ title: "Current", detail: "Current synthetic memory" }),
    updated_at: "2026-12-22"
  }]);
  let currentVectorId;
  const env = {
    DB: db,
    LALA_SESSION_SECRET: "retrieval-test-secret-that-is-long-enough",
    AI: fakeAi(),
    MEMORY_INDEX: {
      async describe() { return { dimensions: 1024, metric: "cosine" }; },
      async upsert(vectors) { currentVectorId = vectors[0].id; },
      async query() {
        return { matches: [
          { id: "old-generation-vector", score: 0.999, metadata: { memory_id: "versioned-memory", content_hash: "old-content-hash" } },
          { id: currentVectorId, score: 0.71, metadata: { memory_id: "versioned-memory" } }
        ] };
      }
    }
  };

  const result = await retrieveRelevantMemories(env, "user-a", "Current synthetic memory?");
  assert.equal(result.status, "ok");
  assert.deepEqual(result.memories.map(memory => memory.id), ["versioned-memory"]);
  assert.equal(result.memories[0].score, 0.71,
    "the old generation's higher score must not affect current-memory ranking");
});
