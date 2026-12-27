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
const uuid = "550e8400-e29b-41d4-a716-446655440000";

const encode = (value) => Buffer.from(JSON.stringify(value)).toString("base64url");
async function tokenFor(sub, overrides = {}) {
  const now = Math.floor(Date.now() / 1000);
  const header = encode({ alg: "HS256", typ: "JWT" });
  const payload = encode({
    sub, iat: now, exp: now + 900,
    iss: "lala360", aud: "lala360-api",
    ...overrides
  });
  const input = header + "." + payload;
  const key = await crypto.subtle.importKey(
    "raw", new TextEncoder().encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]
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
          if (db.deletions.has(deletionUser + ":" + deletionId) || db.rows.has(key)) return { meta: { changes: 0 } };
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
        if (sql.includes("WHERE user_id = ? AND id = ?")) {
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
      },
    };
  }

  async batch(statements) {
    const results = [];
    for (const statement of statements) results.push(await statement.run());
    return results;
  }
}

async function requestFor(sub, method, path = "/v1/memories", body) {
  const auth = await tokenFor(sub);
  return new Request("https://lala360.test" + path, {
    method,
    headers: {
      Authorization: "Bearer " + auth,
      ...(body === undefined ? {} : { "Content-Type": "application/json" })
    },
    ...(body === undefined ? {} : { body: JSON.stringify(body) })
  });
}

async function call(db, sub, method, path, body) {
  const request = await requestFor(sub, method, path, body);
  return worker.fetch(request, { ...envBase, DB: db });
}

test("same UUID submitted ten times creates exactly one record", async () => {
  const db = new FakeD1();
  const responses = [];
  for (let attempt = 0; attempt < 10; attempt += 1) {
    responses.push(await call(db, "user-a", "POST", "/v1/memories", {
      id: uuid, content: "Türkçe hafıza 🎂", type: "manual"
    }));
  }
  assert.deepEqual(responses.map(response => response.status), Array(10).fill(200));
  assert.equal(db.rows.size, 1);
  const body = await responses[0].json();
  assert.equal(body.data.content, "Türkçe hafıza 🎂");
  assert.ok(body.request_id);
});

test("same UUID with different content returns 409 and preserves original row", async () => {
  const db = new FakeD1();
  assert.equal((await call(db, "user-a", "POST", "/v1/memories", { id: uuid, content: "ilk" })).status, 200);
  const conflict = await call(db, "user-a", "POST", "/v1/memories", { id: uuid, content: "değiştirilmiş" });
  assert.equal(conflict.status, 409);
  assert.equal((await conflict.json()).error.code, "MEMORY_ID_CONFLICT");
  assert.equal([...db.rows.values()][0].content, "ilk");
});

test("concurrent retries with one UUID are idempotent", async () => {
  const db = new FakeD1();
  const responses = await Promise.all(Array.from({ length: 25 }, () =>
    call(db, "user-a", "POST", "/v1/memories", { id: uuid, content: "aynı içerik" })
  ));
  assert.ok(responses.every(response => response.status === 200));
  assert.equal(db.rows.size, 1);
});

test("user A and user B are isolated for list, update and delete", async () => {
  const db = new FakeD1();
  assert.equal((await call(db, "user-a", "POST", "/v1/memories", { id: uuid, content: "A'nın özel notu" })).status, 200);

  const bList = await call(db, "user-b", "GET");
  assert.deepEqual((await bList.json()).data, []);

  const bUpdate = await call(db, "user-b", "PUT", "/v1/memories/" + uuid, { content: "B'nin denemesi" });
  assert.equal(bUpdate.status, 404);
  const bDelete = await call(db, "user-b", "DELETE", "/v1/memories/" + uuid);
  assert.equal(bDelete.status, 200);
  assert.equal(db.deletions.has("user-b:" + uuid), true);

  const aList = await call(db, "user-a", "GET");
  assert.equal((await aList.json()).data[0].content, "A'nın özel notu");
  assert.equal(db.rows.size, 1);
});

test("same UUID can exist independently for different authenticated users", async () => {
  const db = new FakeD1();
  assert.equal((await call(db, "user-a", "POST", "/v1/memories", { id: uuid, content: "A" })).status, 200);
  assert.equal((await call(db, "user-b", "POST", "/v1/memories", { id: uuid, content: "B" })).status, 200);
  assert.equal(db.rows.size, 2);
  assert.equal((await (await call(db, "user-a", "GET")).json()).data[0].content, "A");
  assert.equal((await (await call(db, "user-b", "GET")).json()).data[0].content, "B");
});

test("deleted memory cannot return through GET, PUT or POST retry", async () => {
  const db = new FakeD1();
  assert.equal((await call(db, "user-a", "POST", "/v1/memories", {
    id: uuid, content: "silinmesi gereken not"
  })).status, 200);

  const firstDelete = await call(db, "user-a", "DELETE", "/v1/memories/" + uuid);
  assert.equal(firstDelete.status, 200);
  const tombstone = db.deletions.get("user-a:" + uuid);
  assert.ok(tombstone?.deleted_at);
  assert.equal(db.rows.size, 0);

  const repeatedDelete = await call(db, "user-a", "DELETE", "/v1/memories/" + uuid);
  assert.equal(repeatedDelete.status, 200);
  assert.equal(db.deletions.get("user-a:" + uuid).deleted_at, tombstone.deleted_at);

  const list = await call(db, "user-a", "GET");
  assert.deepEqual((await list.json()).data, []);

  const update = await call(db, "user-a", "PUT", "/v1/memories/" + uuid, {
    content: "silinmiş notu güncelleme denemesi"
  });
  assert.equal(update.status, 404);

  const retry = await call(db, "user-a", "POST", "/v1/memories", {
    id: uuid, content: "silinmiş notu yeniden oluşturma denemesi"
  });
  assert.equal(retry.status, 409);
  assert.equal((await retry.json()).error.code, "MEMORY_DELETED");
  assert.equal(db.rows.size, 0);
});

test("a tombstone in one account does not block the same UUID in another account", async () => {
  const db = new FakeD1();
  const deletion = await call(db, "user-b", "DELETE", "/v1/memories/" + uuid);
  assert.equal(deletion.status, 200);
  assert.equal(db.deletions.has("user-b:" + uuid), true);

  const createForA = await call(db, "user-a", "POST", "/v1/memories", {
    id: uuid, content: "A hesabının bağımsız kaydı"
  });
  assert.equal(createForA.status, 200);
  assert.equal(db.rows.has("user-a:" + uuid), true);
  assert.equal(db.rows.has("user-b:" + uuid), false);
  assert.equal((await (await call(db, "user-a", "GET")).json()).data.length, 1);
  assert.deepEqual((await (await call(db, "user-b", "GET")).json()).data, []);
});

test("API rejects malformed UUID and content longer than 10000 characters", async () => {
  const db = new FakeD1();
  const badId = await call(db, "user-a", "POST", "/v1/memories", { id: "not-a-uuid", content: "x" });
  assert.equal(badId.status, 400);
  assert.equal((await badId.json()).error.code, "MEMORY_ID_INVALID");

  const tooLong = await call(db, "user-a", "POST", "/v1/memories", { id: uuid, content: "x".repeat(10001) });
  assert.equal(tooLong.status, 400);
  assert.equal((await tooLong.json()).error.code, "MEMORY_CONTENT_INVALID");
});

test("missing or invalid session is rejected before database access", async () => {
  const db = new FakeD1();
  const response = await worker.fetch(new Request("https://lala360.test/v1/memories", { method: "GET" }), { ...envBase, DB: db });
  assert.equal(response.status, 401);
  assert.equal((await response.json()).error.code, "AUTH_INVALID");
  assert.equal(db.rows.size, 0);
});

test("invalid JWT time, issuer and audience claims fail closed before database access", async () => {
  const now = Math.floor(Date.now() / 1000);
  const invalidClaims = [
    { exp: now - 1 },
    { iss: "another-service" },
    { aud: "another-api" },
    { nbf: now + 120 },
    { exp: now + 90000 }
  ];

  for (const claims of invalidClaims) {
    const db = new FakeD1();
    const token = await tokenFor("user-a", claims);
    const response = await worker.fetch(new Request("https://lala360.test/v1/memories", {
      method: "GET",
      headers: { Authorization: "Bearer " + token }
    }), { ...envBase, DB: db });

    assert.equal(response.status, 401);
    assert.equal((await response.json()).error.code, "AUTH_INVALID");
    assert.equal(db.rows.size, 0);
  }
});

test("missing session verification configuration fails closed", async () => {
  const db = new FakeD1();
  const token = await tokenFor("user-a");
  const response = await worker.fetch(new Request("https://lala360.test/v1/memories", {
    method: "GET",
    headers: { Authorization: "Bearer " + token }
  }), {
    DB: db,
    LALA_SESSION_ISSUER: envBase.LALA_SESSION_ISSUER,
    LALA_SESSION_AUDIENCE: envBase.LALA_SESSION_AUDIENCE
  });

  assert.equal(response.status, 503);
  assert.equal((await response.json()).error.code, "AUTH_NOT_CONFIGURED");
  assert.equal(db.rows.size, 0);
});

test("legacy /chat contract remains unchanged", async () => {
  const response = await worker.fetch(new Request("https://lala360.test/chat", {
    method: "POST",
    headers: { Authorization: "Bearer legacy-client-token", "Content-Type": "application/json" },
    body: JSON.stringify({ message: "Merhaba", history: [], memories: [] })
  }), {
    LALA_CLIENT_TOKEN: "legacy-client-token",
    AI: { run: async () => ({ response: "Legacy yanıt." }) }
  });
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { reply: "Legacy yanıt." });
});

test("legacy /chat still rejects a missing legacy client token", async () => {
  const response = await worker.fetch(new Request("https://lala360.test/chat", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ message: "Merhaba" })
  }), { LALA_CLIENT_TOKEN: "legacy-client-token", AI: { run: async () => ({ response: "should not run" }) } });
  assert.equal(response.status, 401);
});
