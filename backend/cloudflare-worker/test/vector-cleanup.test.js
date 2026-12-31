import test from "node:test";
import assert from "node:assert/strict";
import { processVectorCleanupQueue, processVectorOrphanCleanupQueue, purgeCompletedOrphanCleanupRecords } from "../src/vector_cleanup.js";

function fakeQueue(rows, table = "memory_vector_cleanup") {
  const jobs = rows.map(row => ({ ...row }));
  const sync = [{ user_id: "user-a", memory_id: "m1" }];
  const db = {
    jobs, sync,
    prepare(sql) {
      let values = [];
      return {
        bind(...args) { values = args; return this; },
        async all() {
          const [nowA, nowB, limit] = values;
          return { results: jobs.filter(row =>
            (row.status === "pending" && row.next_attempt_at <= nowA) ||
            (row.status === "processing" && row.lease_until <= nowB)
          ).slice(0, limit) };
        },
        async run() {
          if (sql.startsWith(`UPDATE ${table} SET status = 'processing'`)) {
            const [lease, token, id, nowA, nowB] = values;
            const row = jobs.find(item => item.id === id &&
              ((item.status === "pending" && item.next_attempt_at <= nowA) ||
               (item.status === "processing" && item.lease_until <= nowB)));
            if (!row) return { meta: { changes: 0 } };
            Object.assign(row, { status: "processing", lease_until: lease, lease_token: token });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith(`UPDATE ${table} SET status = 'completed'`)) {
            const [completed, id, token, now] = values;
            const row = jobs.find(item => item.id === id && item.status === "processing" &&
              item.lease_token === token && item.lease_until > now);
            if (!row) return { meta: { changes: 0 } };
            Object.assign(row, { status: "completed", completed_at: completed, lease_until: null });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith(`UPDATE ${table} SET status = ?`)) {
            const [status, attempts, next, id, token, now] = values;
            const row = jobs.find(item => item.id === id && item.status === "processing" &&
              item.lease_token === token && item.lease_until > now);
            if (!row) return { meta: { changes: 0 } };
            Object.assign(row, { status, attempts, next_attempt_at: next, lease_until: null, last_error_code: "VECTOR_DELETE_FAILED" });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("DELETE FROM memory_vector_sync")) {
            const [user, memory, vectorId, jobId, token] = values;
            const owner = jobs.find(item => item.id === jobId && item.status === "completed" && item.lease_token === token);
            if (!owner) return { meta: { changes: 0 } };
            const before = sync.length;
            for (let i = sync.length - 1; i >= 0; i--) {
              if (sync[i].user_id === user && sync[i].memory_id === memory &&
                  (sync[i].vector_id === vectorId || sync[i].vector_id == null)) sync.splice(i, 1);
            }
            return { meta: { changes: before - sync.length } };
          }
          throw new Error("Unexpected SQL " + sql);
        }
      };
    },
    async batch(statements) {
      const results = [];
      for (const statement of statements) results.push(await statement.run());
      return results;
    }
  };
  return db;
}

const fixedNow = "2026-12-29T12:00:00.000Z";
const baseJob = {
  id: 1, user_id: "user-a", memory_id: "m1", vector_id: "exact-vector-id",
  status: "pending", attempts: 0, next_attempt_at: "2026-12-29T11:59:00.000Z",
  lease_until: null, lease_token: null
};

test("cleanup deletes the exact persisted vector ID and completes the job", async () => {
  const DB = fakeQueue([baseJob]);
  const deleted = [];
  const result = await processVectorCleanupQueue({
    DB, MEMORY_INDEX: { async deleteByIds(ids) { deleted.push(...ids); } }
  }, { now: fixedNow });
  assert.deepEqual(deleted, ["exact-vector-id"]);
  assert.equal(DB.jobs[0].status, "completed");
  assert.equal(DB.sync.length, 0);
  assert.equal(result.processed, 1);
});

test("transient vector failure schedules a retry without losing the job", async () => {
  const DB = fakeQueue([baseJob]);
  const result = await processVectorCleanupQueue({
    DB, MEMORY_INDEX: { async deleteByIds() { throw new Error("synthetic outage"); } }
  }, { now: fixedNow });
  assert.equal(result.processed, 1);
  assert.equal(DB.jobs[0].status, "pending");
  assert.equal(DB.jobs[0].attempts, 1);
  assert.equal(DB.jobs[0].next_attempt_at, "2026-12-29T12:01:00.000Z");
  assert.equal(DB.jobs[0].last_error_code, "VECTOR_DELETE_FAILED");
});

test("expired processing lease can be reclaimed after worker interruption", async () => {
  const DB = fakeQueue([{ ...baseJob, status: "processing", lease_until: "2026-12-29T11:59:00.000Z" }]);
  const deleted = [];
  await processVectorCleanupQueue({
    DB, MEMORY_INDEX: { async deleteByIds(ids) { deleted.push(...ids); } }
  }, { now: fixedNow });
  assert.deepEqual(deleted, ["exact-vector-id"]);
  assert.equal(DB.jobs[0].status, "completed");
});

test("cleanup is skipped safely when Vectorize is unavailable", async () => {
  const DB = fakeQueue([baseJob]);
  const result = await processVectorCleanupQueue({ DB }, { now: fixedNow });
  assert.deepEqual(result, { processed: 0, skipped: true });
  assert.equal(DB.jobs[0].status, "pending");
});

test("stale worker failure cannot overwrite a newer worker's completed claim", async () => {
  const DB = fakeQueue([baseJob]);
  let rejectFirst;
  let started;
  const firstStarted = new Promise(resolve => { started = resolve; });
  const first = processVectorCleanupQueue({
    DB,
    MEMORY_INDEX: { deleteByIds() {
      return new Promise((_resolve, reject) => {
        rejectFirst = reject;
        started();
      });
    } }
  }, { now: fixedNow });

  await firstStarted;
  const laterNow = "2026-12-29T12:06:00.000Z";
  await processVectorCleanupQueue({
    DB, MEMORY_INDEX: { async deleteByIds() {} }
  }, { now: laterNow });

  assert.equal(DB.jobs[0].status, "completed");
  const winningToken = DB.jobs[0].lease_token;
  rejectFirst(new Error("late failure from stale worker"));
  await first;

  assert.equal(DB.jobs[0].status, "completed");
  assert.equal(DB.jobs[0].lease_token, winningToken);
  assert.equal(DB.jobs[0].attempts, 0);
});

test("cleanup enters terminal failed state only after the six-hour retry", async () => {
  const DB = fakeQueue([{ ...baseJob, attempts: 5 }]);
  await processVectorCleanupQueue({
    DB, MEMORY_INDEX: { async deleteByIds() { throw new Error("synthetic outage"); } }
  }, { now: fixedNow });
  assert.equal(DB.jobs[0].status, "failed");
  assert.equal(DB.jobs[0].attempts, 6);
});


test("Vectorize timeout is treated as a transient failure and retains the tombstone job", async () => {
  const DB = fakeQueue([baseJob]);
  const result = await processVectorCleanupQueue({
    DB,
    MEMORY_INDEX: { async deleteByIds() { throw new Error("synthetic timeout"); } }
  }, { now: fixedNow });

  assert.equal(result.processed, 1);
  assert.equal(DB.jobs[0].status, "pending");
  assert.equal(DB.jobs[0].attempts, 1);
  assert.equal(DB.jobs[0].last_error_code, "VECTOR_DELETE_FAILED");
});

test("same memory ID in two accounts deletes two distinct persisted vector IDs", async () => {
  const DB = fakeQueue([
    { ...baseJob, id: 11, user_id: "user-a", memory_id: "shared-memory-id", vector_id: "vector-user-a" },
    { ...baseJob, id: 12, user_id: "user-b", memory_id: "shared-memory-id", vector_id: "vector-user-b" }
  ]);
  const deleted = [];
  const result = await processVectorCleanupQueue({
    DB,
    MEMORY_INDEX: { async deleteByIds(ids) { deleted.push(...ids); } }
  }, { now: fixedNow });

  assert.equal(result.processed, 2);
  assert.deepEqual(deleted.sort(), ["vector-user-a", "vector-user-b"]);
  assert.equal(DB.jobs.every(job => job.status === "completed"), true);
});

test("repeated scheduled execution does not duplicate completed vector deletion", async () => {
  const DB = fakeQueue([baseJob]);
  const deleted = [];
  const env = { DB, MEMORY_INDEX: { async deleteByIds(ids) { deleted.push(...ids); } } };

  await processVectorCleanupQueue(env, { now: fixedNow });
  await processVectorCleanupQueue(env, { now: fixedNow });

  assert.deepEqual(deleted, ["exact-vector-id"]);
  assert.equal(DB.jobs[0].status, "completed");
});


test("orphan cleanup removes the exact stale version without touching current sync state", async () => {
  const staleVectorId = "version-v1-vector";
  const DB = fakeQueue([{
    ...baseJob, id: 91, memory_id: "same-memory",
    vector_id: staleVectorId
  }], "memory_vector_orphan_cleanup");
  DB.sync[0].memory_id = "same-memory";
  DB.sync[0].vector_id = "version-v2-vector";
  const deleted = [];
  const result = await processVectorOrphanCleanupQueue({
    DB,
    MEMORY_INDEX: { async deleteByIds(ids) { deleted.push(...ids); } }
  }, { now: fixedNow });

  assert.equal(result.processed, 1);
  assert.deepEqual(deleted, [staleVectorId]);
  assert.equal(DB.jobs[0].status, "completed");
  assert.equal(DB.sync[0].vector_id, "version-v2-vector",
    "cleaning an older vector version must not erase the current sync pointer");
});


test("orphan cleanup retention purges only completed rows older than 90 days in bounded batches", async () => {
  let sqlSeen = "";
  let valuesSeen = [];
  const DB = {
    prepare(sql) {
      sqlSeen = sql;
      return {
        bind(...values) { valuesSeen = values; return this; },
        async run() { return { meta: { changes: 2 } }; }
      };
    }
  };
  const result = await purgeCompletedOrphanCleanupRecords({ DB }, {
    now: "2026-12-31T00:00:00.000Z",
    limit: 40
  });

  assert.deepEqual(result, { deleted: 2, skipped: false });
  assert.match(sqlSeen, /status = 'completed'/);
  assert.match(sqlSeen, /completed_at IS NOT NULL/);
  assert.match(sqlSeen, /ORDER BY completed_at ASC LIMIT \?/);
  assert.equal(valuesSeen[0], "2026-10-02T00:00:00.000Z");
  assert.equal(valuesSeen[1], 40);
});
