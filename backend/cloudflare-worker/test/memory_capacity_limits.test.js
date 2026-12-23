import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { retrieveRelevantMemories, deleteMemoryVector } from "../src/memory_retrieval.js";

const SECRET = "synthetic-capacity-test-secret-at-least-32-bytes";

function makeRows(count) {
  return Array.from({ length: count }, (_, i) => ({
    id: `mem-${String(i + 1).padStart(5, "0")}`,
    user_id: "synthetic-user",
    content: JSON.stringify({ title: "Synthetic", detail: `Synthetic memory ${i + 1}` }),
    updated_at: new Date(Date.UTC(2026, 0, 1, 0, 0, i)).toISOString(),
    created_at: new Date(Date.UTC(2026, 0, 1, 0, 0, i)).toISOString(),
    type: "manual"
  }));
}

function fakeDb(rows, { failFirstMemoryQuery = false } = {}) {
  const sync = [];
  const counts = { all: 0, run: 0, memoryQueries: 0 };
  let shouldFail = failFirstMemoryQuery;
  return {
    sync, counts,
    prepare(sql) {
      let args = [];
      return {
        bind(...values) { args = values; return this; },
        async all() {
          counts.all++;
          if (sql.includes("FROM memories m") && sql.includes("ORDER BY m.updated_at DESC")) {
            counts.memoryQueries++;
            if (shouldFail) { shouldFail = false; throw new Error("synthetic D1 failure"); }
            const [owner, limit] = args;
            return { results: rows.filter(r => r.user_id === owner)
              .sort((a, b) => b.updated_at.localeCompare(a.updated_at)).slice(0, limit) };
          }
          if (sql.includes("FROM memory_vector_sync")) {
            const [owner] = args;
            return { results: sync.filter(r => r.user_id === owner) };
          }
          if (sql.includes("m.id IN")) {
            const [owner, ...ids] = args;
            return { results: rows.filter(r => r.user_id === owner && ids.includes(r.id)) };
          }
          throw new Error("Unexpected D1 all query: " + sql);
        },
        async run() {
          counts.run++;
          if (sql.startsWith("INSERT INTO memory_vector_sync")) {
            const [user_id, memory_id, content_hash, embedding_model, tenant_key, updated_at] = args;
            const old = sync.find(r => r.user_id === user_id && r.memory_id === memory_id);
            if (old) Object.assign(old, { content_hash, embedding_model, tenant_key, updated_at });
            else sync.push({ user_id, memory_id, content_hash, embedding_model, tenant_key, updated_at });
            return { meta: { changes: 1 } };
          }
          throw new Error("Unexpected D1 run query: " + sql);
        }
      };
    }
  };
}

function harness(rows, options = {}) {
  const DB = fakeDb(rows, options);
  const counts = { ai: 0, upsert: 0, delete: 0, query: 0, vectorIds: new Set() };
  const AI = { async run(_model, input) {
    counts.ai++;
    const texts = Array.isArray(input.text) ? input.text : [input.text];
    return { data: texts.map(text => {
      const vector = new Array(1024).fill(0);
      vector[0] = 1;
      vector[1] = text.length / 10000;
      return vector;
    }) };
  } };
  const MEMORY_INDEX = {
    async describe() { return { dimensions: 1024, metric: "cosine" }; },
    async upsert(records) {
      counts.upsert++;
      records.forEach(r => counts.vectorIds.add(r.metadata.memory_id));
      return { mutationId: "synthetic-upsert" };
    },
    async deleteByIds(ids) { counts.delete++; ids.forEach(id => counts.vectorIds.delete(id)); },
    async query() { counts.query++; return { matches: [] }; }
  };
  return { env: { DB, AI, MEMORY_INDEX, LALA_SESSION_SECRET: SECRET }, DB, counts };
}

test("T1: cold indexing caps the corpus at 500 for all requested sizes", async () => {
  for (const n of [499, 500, 501, 1000, 5000]) {
    const rows = makeRows(n);
    const h = harness(rows);
    const result = await retrieveRelevantMemories(h.env, "synthetic-user", "synthetic query");
    const expected = Math.min(n, 500);
    assert.equal(result.status, "ok", `N=${n}`);
    assert.equal(result.trace.corpus_memory_count, expected, `corpus N=${n}`);
    assert.equal(result.trace.corpus_truncated, n > 500, `truncated N=${n}`);
    assert.equal(result.trace.indexed_memory_count, expected, `indexed N=${n}`);
    assert.equal(h.counts.upsert, Math.ceil(expected / 16), `upsert batches N=${n}`);
    assert.equal(h.counts.ai, Math.ceil(expected / 16) + 1, `embedding batches plus query N=${n}`);
    assert.equal(h.DB.counts.run, expected, `sync writes N=${n}`);
    assert.equal(h.counts.vectorIds.has(`mem-${String(n).padStart(5, "0")}`), true, `newest row included N=${n}`);
    assert.equal(h.counts.vectorIds.has("mem-00001"), n <= 500, `oldest row inclusion N=${n}`);
    if (n > 500) {
      assert.equal(h.counts.vectorIds.has(`mem-${String(n - 499).padStart(5, "0")}`), true,
        `oldest row inside 500-row window N=${n}`);
      assert.equal(h.counts.vectorIds.has(`mem-${String(n - 500).padStart(5, "0")}`), false,
        `501st-oldest row excluded N=${n}`);
    }
  }
});

test("T2/T3: adding a newer row leaves the former window edge vector; updating an excluded row does not reindex it", async () => {
  const rows = makeRows(501);
  const h = harness(rows);
  await retrieveRelevantMemories(h.env, "synthetic-user", "first query");
  assert.equal(h.counts.vectorIds.has("mem-00002"), true);
  rows.push({
    id: "mem-newest", user_id: "synthetic-user", content: "new synthetic row",
    created_at: "2027-01-01T00:00:00.000Z", updated_at: "2027-01-01T00:00:00.000Z", type: "manual"
  });
  const before = h.counts.upsert;
  await retrieveRelevantMemories(h.env, "synthetic-user", "second query");
  assert.equal(h.counts.vectorIds.has("mem-00002"), true, "out-of-window physical vector is not automatically removed");
  assert.equal(h.counts.upsert, before + 1, "only the newly admitted row is embedded");
  const old = rows.find(r => r.id === "mem-00002");
  old.content = "updated while outside the 500-row window";
  const after = h.counts.upsert;
  await retrieveRelevantMemories(h.env, "synthetic-user", "third query");
  assert.equal(h.counts.upsert, after, "excluded updated row is not reindexed");
});

test("T5: vector delete failure is surfaced; a later explicit retry can succeed", async () => {
  let attempts = 0;
  const index = { async deleteByIds() { attempts++; if (attempts === 1) throw new Error("synthetic vector outage"); } };
  await assert.rejects(deleteMemoryVector(index, "synthetic-id", "synthetic-user", SECRET), /synthetic vector outage/);
  assert.equal(attempts, 1);
  assert.equal(await deleteMemoryVector(index, "synthetic-id", "synthetic-user", SECRET), true);
  assert.equal(attempts, 2);
});

test("T6: a one-shot D1 indexing-query failure fails closed; next request retries the full sync", async () => {
  const h = harness(makeRows(100), { failFirstMemoryQuery: true });
  const failed = await retrieveRelevantMemories(h.env, "synthetic-user", "query");
  assert.equal(failed.status, "error");
  assert.equal(h.counts.ai, 0);
  assert.equal(h.counts.upsert, 0);
  const retried = await retrieveRelevantMemories(h.env, "synthetic-user", "query");
  assert.equal(retried.status, "ok");
  assert.equal(retried.trace.indexed_memory_count, 100);
  assert.equal(h.counts.upsert, 7);
  assert.equal(h.DB.counts.run, 100);
});

test("T9: Android MainActivity does not call GET /v1/memories", async () => {
  const source = await readFile(new URL("../../../app/src/main/java/com/lala360/app/MainActivity.kt", import.meta.url), "utf8");
  assert.equal(source.includes("/v1/memories"), false);
  assert.equal(source.includes("saved_memories"), true);
  assert.equal(source.includes("/chat"), true);
});
