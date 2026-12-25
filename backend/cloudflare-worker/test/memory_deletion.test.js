import test from "node:test";
import assert from "node:assert/strict";
import { webcrypto } from "node:crypto";
import worker from "../src/index.js";

if (!globalThis.crypto) globalThis.crypto = webcrypto;

const secret = "local-ci-test-secret-at-least-32-bytes";
const envBase = {
  LALA_SESSION_SECRET: secret,
  LALA_SESSION_ISSUER: "lala360",
  LALA_SESSION_AUDIENCE: "lala360-api"
};
const memoryId = "550e8400-e29b-41d4-a716-446655440000";

const encode = value => Buffer.from(JSON.stringify(value)).toString("base64url");

async function tokenFor(sub) {
  const now = Math.floor(Date.now() / 1000);
  const header = encode({ alg: "HS256", typ: "JWT" });
  const payload = encode({ sub, iat: now, exp: now + 900, iss: "lala360", aud: "lala360-api" });
  const input = header + "." + payload;
  const key = await crypto.subtle.importKey(
    "raw", new TextEncoder().encode(secret),
    { name: "HMAC", hash: "SHA-256" }, false, ["sign"]
  );
  const signature = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(input));
  return input + "." + Buffer.from(signature).toString("base64url");
}

class FakeD1 {
  constructor() {
    this.rows = new Map();
    this.deletions = new Map();
  }

  prepare(sql) {
    const db = this;
    let values = [];
    return {
      bind(...args) { values = args; return this; },
      async run() {
        if (sql.startsWith("INSERT INTO memory_deletions")) {
          const [userId, id, deletedAt] = values;
          const key = userId + ":" + id;
          if (!db.deletions.has(key)) db.deletions.set(key, { user_id: userId, memory_id: id, deleted_at: deletedAt });
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("INSERT INTO memories")) {
          const [userId, id, content, type, createdAt, updatedAt, deletionUser, deletionId] = values;
          const key = userId + ":" + id;
          if (db.deletions.has(deletionUser + ":" + deletionId) || db.rows.has(key)) {
            return { meta: { changes: 0 } };
          }
          db.rows.set(key, { user_id: userId, id, content, type, created_at: createdAt, updated_at: updatedAt });
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("UPDATE memories")) {
          const [content, type, updatedAt, userId, id, deletionUser, deletionId] = values;
          const key = userId + ":" + id;
          const row = db.rows.get(key);
          if (!row || db.deletions.has(deletionUser + ":" + deletionId)) return { meta: { changes: 0 } };
          db.rows.set(key, { ...row, content, type, updated_at: updatedAt });
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("DELETE FROM memories")) {
          const [userId, id] = values;
          return { meta: { changes: db.rows.delete(userId + ":" + id) ? 1 : 0 } };
        }
        throw new Error("Unexpected D1 run SQL: " + sql);
      },
      async first() {
        if (sql.includes("FROM memory_deletions")) {
          const [userId, id] = values;
          const row = db.deletions.get(userId + ":" + id);
          return row ? { memory_id: row.memory_id } : null;
        }
        if (sql.includes("FROM memories WHERE user_id = ? AND id = ?")) {
          const [userId, id] = values;
          const row = db.rows.get(userId + ":" + id);
          if (!row) return null;
          const { user_id, ...publicRow } = row;
          return publicRow;
        }
        throw new Error("Unexpected D1 first SQL: " + sql);
      },
      async all() {
        if (sql.includes("FROM memories m")) {
          const [userId] = values;
          const results = [...db.rows.values()]
            .filter(row => row.user_id === userId && !db.deletions.has(userId + ":" + row.id))
            .sort((a, b) => b.created_at.localeCompare(a.created_at))
            .map(({ user_id, ...row }) => row);
          return { results };
        }
        throw new Error("Unexpected D1 all SQL: " + sql);
      }
    };
  }

  async batch(statements) {
    const results = [];
    for (const statement of statements) results.push(await statement.run());
    return results;
  }
}

async function call(db, userId, method, path, body) {
  const token = await tokenFor(userId);
  return worker.fetch(new Request("https://lala360.test" + path, {
    method,
    headers: {
      Authorization: "Bearer " + token,
      ...(body === undefined ? {} : { "Content-Type": "application/json" })
    },
    ...(body === undefined ? {} : { body: JSON.stringify(body) })
  }), { ...envBase, DB: db });
}

test("delete writes an account-scoped tombstone and removes memory content", async () => {
  const db = new FakeD1();
  const created = await call(db, "user-a", "POST", "/v1/memories", {
    id: memoryId, content: "Gizli not", type: "manual"
  });
  assert.equal(created.status, 200);
  const deleted = await call(db, "user-a", "DELETE", "/v1/memories/" + memoryId);
  assert.equal(deleted.status, 200);
  assert.equal(db.rows.size, 0);
  assert.equal(db.deletions.size, 1);
  assert.equal(db.deletions.get("user-a:" + memoryId).memory_id, memoryId);
  assert.equal(JSON.stringify([...db.deletions.values()]).includes("Gizli not"), false);
});

test("repeated delete is idempotent and keeps the original tombstone", async () => {
  const db = new FakeD1();
  await call(db, "user-a", "POST", "/v1/memories", { id: memoryId, content: "Not" });
  const first = await call(db, "user-a", "DELETE", "/v1/memories/" + memoryId);
  const originalTimestamp = db.deletions.get("user-a:" + memoryId).deleted_at;
  const second = await call(db, "user-a", "DELETE", "/v1/memories/" + memoryId);
  assert.equal(first.status, 200);
  assert.equal(second.status, 200);
  assert.equal(db.deletions.size, 1);
  assert.equal(db.deletions.get("user-a:" + memoryId).deleted_at, originalTimestamp);
});

test("a deleted UUID cannot be recreated and is not returned by list", async () => {
  const db = new FakeD1();
  await call(db, "user-a", "POST", "/v1/memories", { id: memoryId, content: "Silinmiş not" });
  await call(db, "user-a", "DELETE", "/v1/memories/" + memoryId);
  const recreated = await call(db, "user-a", "POST", "/v1/memories", { id: memoryId, content: "Tekrar deneme" });
  assert.equal(recreated.status, 409);
  assert.equal((await recreated.json()).error.code, "MEMORY_DELETED");
  const listed = await call(db, "user-a", "GET", "/v1/memories");
  assert.deepEqual((await listed.json()).data, []);
  assert.equal(db.rows.size, 0);
});

test("one account's tombstone does not affect another account with the same UUID", async () => {
  const db = new FakeD1();
  await call(db, "user-a", "POST", "/v1/memories", { id: memoryId, content: "A notu" });
  await call(db, "user-b", "POST", "/v1/memories", { id: memoryId, content: "B notu" });
  await call(db, "user-a", "DELETE", "/v1/memories/" + memoryId);
  const bList = await call(db, "user-b", "GET", "/v1/memories");
  const bRows = (await bList.json()).data;
  assert.equal(bRows.length, 1);
  assert.equal(bRows[0].content, "B notu");
  assert.equal(db.rows.size, 1);
  assert.equal(db.deletions.size, 1);
});
