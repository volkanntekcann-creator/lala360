import test from "node:test";
import assert from "node:assert/strict";
import { createHash, createHmac } from "node:crypto";
import worker from "../src/v1.js";

const secret = "test-session-secret-that-is-at-least-32-bytes";
const envBase = {
  LALA_SESSION_SECRET: secret,
  LALA_SESSION_ISSUER: "lala360-test",
  LALA_SESSION_AUDIENCE: "lala360-api"
};

function b64url(value) {
  return Buffer.from(typeof value === "string" ? value : JSON.stringify(value)).toString("base64url");
}

function sessionToken(userId = "user-a", overrides = {}) {
  const header = b64url({ alg: "HS256", typ: "JWT" });
  const payload = b64url({
    sub: userId,
    iss: "lala360-test",
    aud: "lala360-api",
    iat: Math.floor(Date.now() / 1000),
    exp: Math.floor(Date.now() / 1000) + 3600,
    ...overrides
  });
  const signature = createHmac("sha256", secret).update(header + "." + payload).digest("base64url");
  return header + "." + payload + "." + signature;
}

const request = (path, options = {}) => new Request("https://lala360.test" + path, options);
const authHeaders = (userId = "user-a") => ({
  Authorization: "Bearer " + sessionToken(userId),
  "Content-Type": "application/json"
});
const apiEnv = extra => ({
  ...envBase,
  AUTH_CHALLENGE_LIMITER: { limit: async () => ({ success: true }) },
  ...extra
});

function assertErrorContract(response, expectedCode) {
  return response.json().then(body => {
    assert.equal(typeof body.error?.code, "string");
    assert.equal(typeof body.error?.message, "string");
    assert.equal(typeof body.error?.request_id, "string");
    assert.ok(body.error.request_id.length > 0);
    if (expectedCode) assert.equal(body.error.code, expectedCode);
    assert.equal("data" in body, false);
  });
}

function fakeD1() {
  const rows = [];
  const deletions = [];
  const vectorSync = [];
  const vectorCleanup = [];
  const consents = [{ user_id: "user-a", enabled: 1, consent_version: "v1", updated_at: "2026-12-30T00:00:00.000Z" }];
  const consentEvents = [];
  const database = {
    rows,
    deletions,
    vectorSync,
    vectorCleanup,
    consents,
    consentEvents,
    prepare(sql) {
      let values = [];
      return {
        bind(...args) { values = args; return this; },
        async all() {
          if (sql.includes("FROM memory_vector_cleanup")) {
            const [owner] = values;
            return { results: vectorCleanup.filter(row => row.user_id === owner && row.status === "failed")
              .slice(0, 25).map(({ memory_id, status, attempts, next_attempt_at, last_error_code, created_at }) =>
                ({ memory_id, status, attempts, next_attempt_at, last_error_code, created_at })) };
          }
          if (sql.includes("FROM memory_vector_sync")) {
            const [owner] = values;
            return { results: vectorSync.filter(row => row.user_id === owner) };
          }
          if (sql.includes("FROM memories m") && sql.includes(" IN (")) {
            const [owner, ...ids] = values;
            return { results: rows.filter(row => row.user_id === owner && ids.includes(row.id) &&
              !deletions.some(item => item.user_id === owner && item.memory_id === row.id))
              .map(({ id, content }) => ({ id, content })) };
          }
          const [owner] = values;
          return { results: rows.filter(row => row.user_id === owner &&
            !deletions.some(item => item.user_id === owner && item.memory_id === row.id))
            .sort((a, b) => b.created_at.localeCompare(a.created_at))
            .slice(0, 100).map(({ id, content, type, created_at, updated_at }) =>
              ({ id, content, type, created_at, updated_at })) };
        },
        async first() {
          if (sql.includes("FROM memory_consent")) {
            const [owner] = values;
            const row = consents.find(item => item.user_id === owner);
            return row ? { enabled: row.enabled, consent_version: row.consent_version, updated_at: row.updated_at } : null;
          }
          if (sql.includes("AS memory_exists")) {
            const [memoryId, memoryOwner, syncId, syncOwner, cleanupId, cleanupOwner, tombstoneId, tombstoneOwner] = values;
            const cleanup = vectorCleanup.find(item => item.user_id === cleanupOwner && item.memory_id === cleanupId);
            return {
              memory_exists: rows.some(item => item.id === memoryId && item.user_id === memoryOwner) ? 1 : 0,
              sync_exists: vectorSync.some(item => item.memory_id === syncId && item.user_id === syncOwner) ? 1 : 0,
              cleanup_status: cleanup?.status || null,
              tombstone_exists: deletions.some(item => item.user_id === tombstoneOwner && item.memory_id === tombstoneId) ? 1 : 0
            };
          }
          if (sql.includes("FROM memory_deletions")) {
            const [owner, id] = values;
            const row = deletions.find(item => item.user_id === owner && item.memory_id === id);
            return row ? { memory_id: row.memory_id } : null;
          }
          const [id, owner] = values;
          const row = rows.find(item => item.id === id && item.user_id === owner);
          if (!row) return null;
          const { user_id, ...safe } = row;
          return safe;
        },
        async run() {
          if (sql.startsWith("INSERT INTO memory_consent (")) {
            const [user_id, enabled, consent_version, updated_at] = values;
            const row = consents.find(item => item.user_id === user_id);
            if (row) Object.assign(row, { enabled, consent_version, updated_at });
            else consents.push({ user_id, enabled, consent_version, updated_at });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("INSERT INTO memory_consent_events")) {
            const [event_id, user_id, enabled, consent_version, created_at] = values;
            consentEvents.push({ event_id, user_id, enabled, consent_version, source: "android_app", created_at });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("UPDATE memory_vector_cleanup SET status = 'pending'")) {
            const [next_attempt_at, user_id, memory_id] = values;
            const row = vectorCleanup.find(item => item.user_id === user_id &&
              item.memory_id === memory_id && item.status === "failed");
            if (!row) return { meta: { changes: 0 } };
            Object.assign(row, {
              status: "pending", attempts: 0, next_attempt_at,
              lease_until: null, lease_token: null, last_error_code: null
            });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("INSERT INTO memory_vector_cleanup")) {
            const [user_id, memory_id, vector_id, next_attempt_at, created_at] = values;
            if (!vectorCleanup.some(item => item.user_id === user_id && item.memory_id === memory_id)) {
              vectorCleanup.push({ user_id, memory_id, vector_id, status: "pending", attempts: 0, next_attempt_at, created_at, lease_until: null, lease_token: null });
            }
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("INSERT INTO memory_deletions")) {
            const [user_id, memory_id, deleted_at] = values;
            if (!deletions.some(item => item.user_id === user_id && item.memory_id === memory_id)) {
              deletions.push({ user_id, memory_id, deleted_at });
            }
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("INSERT OR IGNORE INTO memories")) {
            const [id, user_id, content, type, created_at, updated_at, consentOwner, deletionOwner, deletionId] = values;
            // Mirror the SQL statement: consent is enforced atomically only when
            // the INSERT itself contains the server-side WHERE EXISTS predicate.
            const consentRequired = sql.includes("WHERE EXISTS (SELECT 1 FROM memory_consent");
            const consentEnabled = !consentRequired ||
              consents.some(item => item.user_id === consentOwner && item.enabled === 1);
            if (!consentEnabled ||
                deletions.some(item => item.user_id === deletionOwner && item.memory_id === deletionId) ||
                rows.some(item => item.id === id && item.user_id === user_id)) {
              return { meta: { changes: 0 } };
            }
            rows.push({ id, user_id, content, type, created_at, updated_at });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("UPDATE memory_vector_cleanup SET status = 'completed'")) {
            const [completed_at, user_id, memory_id] = values;
            const row = vectorCleanup.find(item => item.user_id === user_id && item.memory_id === memory_id);
            if (!row) return { meta: { changes: 0 } };
            Object.assign(row, { status: "completed", completed_at, lease_until: null, lease_token: null });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("UPDATE")) {
            const [content, type, updated_at, id, owner, deletionOwner, deletionId, consentOwner] = values;
            const row = rows.find(item => item.id === id && item.user_id === owner);
            const requiredConsentValue = sql.includes("enabled = 1") ? 1 : sql.includes("enabled = 0") ? 0 : null;
            const consentEnabled = requiredConsentValue === null ||
              consents.some(item => item.user_id === consentOwner && item.enabled === requiredConsentValue);
            if (!row || !consentEnabled ||
                deletions.some(item => item.user_id === deletionOwner && item.memory_id === deletionId)) {
              return { meta: { changes: 0 } };
            }
            Object.assign(row, { content, type, updated_at });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("DELETE FROM memory_vector_sync")) {
            const [owner, memoryId] = values;
            const before = vectorSync.length;
            for (let i = vectorSync.length - 1; i >= 0; i--) {
              if (vectorSync[i].user_id === owner && vectorSync[i].memory_id === memoryId) vectorSync.splice(i, 1);
            }
            return { meta: { changes: before - vectorSync.length } };
          }
          if (sql.startsWith("DELETE")) {
            const [id, owner] = values;
            const index = rows.findIndex(item => item.id === id && item.user_id === owner);
            if (index >= 0) rows.splice(index, 1);
            return { meta: { changes: index >= 0 ? 1 : 0 } };
          }
          throw new Error("Unexpected SQL: " + sql);
        }
      };
    },
    async batch(statements) {
      const results = [];
      for (const statement of statements) results.push(await statement.run());
      return results;
    }
  };
  return database;
}


test("memory consent defaults to disabled and blocks memory for users without a server record", async () => {
  const DB = fakeD1();
  DB.rows.push({
    id: "default-off-memory", user_id: "user-b",
    content: JSON.stringify({ title: "Synthetic", detail: "SYNTHETIC_DEFAULT_OFF_77A1" }),
    type: "manual", created_at: new Date().toISOString(), updated_at: new Date().toISOString()
  });
  const response = await worker.fetch(request("/v1/privacy/memory-consent", {
    headers: authHeaders("user-b")
  }), apiEnv({ DB }));
  assert.equal(response.status, 200);
  assert.deepEqual((await response.json()).data, {
    enabled: false, consent_version: "v1", updated_at: null
  });
  assert.equal(DB.consents.some(row => row.user_id === "user-b"), false);

  let received;
  const chat = await worker.fetch(request("/v1/chat", {
    method: "POST", headers: authHeaders("user-b"),
    body: JSON.stringify({ message: "Bu notu kullanma", memory_permission: true, memory_ids: ["default-off-memory"] })
  }), apiEnv({ DB, AI: { run: async (_model, input) => {
    received = input.messages;
    return { response: "Sabit sentetik yanıt." };
  } } }));
  assert.equal(chat.status, 200);
  assert.equal(JSON.stringify(received).includes("SYNTHETIC_DEFAULT_OFF_77A1"), false);
});

test("explicit consent grant and revocation are audited and gate subsequent chat requests", async () => {
  const DB = fakeD1();
  DB.consents.splice(0);
  DB.rows.push({
    id: "consent-test-memory", user_id: "user-a",
    content: JSON.stringify({ title: "Synthetic", detail: "SYNTHETIC_CONSENT_SECRET_9A2F" }),
    type: "manual", created_at: new Date().toISOString(), updated_at: new Date().toISOString()
  });
  const chat = async () => {
    let received;
    const response = await worker.fetch(request("/v1/chat", {
      method: "POST", headers: authHeaders("user-a"),
      body: JSON.stringify({ message: "Bunu hatırla?", memory_permission: true, memory_ids: ["consent-test-memory"] })
    }), apiEnv({ DB, AI: { run: async (_model, input) => {
      received = input.messages;
      return { response: "Sabit sentetik yanıt." };
    } } }));
    assert.equal(response.status, 200);
    return JSON.stringify(received).includes("SYNTHETIC_CONSENT_SECRET_9A2F");
  };

  assert.equal(await chat(), false);
  const grant = await worker.fetch(request("/v1/privacy/memory-consent", {
    method: "PUT", headers: authHeaders("user-a"),
    body: JSON.stringify({ enabled: true, consent_version: "v1" })
  }), apiEnv({ DB }));
  assert.equal(grant.status, 200);
  assert.equal((await grant.json()).data.enabled, true);
  assert.deepEqual(DB.consentEvents.map(event => event.enabled), [1]);
  assert.equal(await chat(), true);

  const revoke = await worker.fetch(request("/v1/privacy/memory-consent", {
    method: "PUT", headers: authHeaders("user-a"),
    body: JSON.stringify({ enabled: false, consent_version: "v1" })
  }), apiEnv({ DB }));
  assert.equal(revoke.status, 200);
  assert.equal((await revoke.json()).data.enabled, false);
  assert.deepEqual(DB.consentEvents.map(event => event.enabled), [1, 0]);
  assert.equal(await chat(), false);
});

test("invalid consent payload and unauthenticated consent requests cannot change permission", async () => {
  const DB = fakeD1();
  const missing = await worker.fetch(request("/v1/privacy/memory-consent", { method: "GET" }), apiEnv({ DB }));
  assert.equal(missing.status, 401);
  const invalid = await worker.fetch(request("/v1/privacy/memory-consent", {
    method: "PUT", headers: authHeaders("user-b"),
    body: JSON.stringify({ enabled: true, consent_version: "unknown", user_id: "user-a" })
  }), apiEnv({ DB }));
  assert.equal(invalid.status, 400);
  assert.equal(DB.consents.some(row => row.user_id === "user-b"), false);
  assert.equal(DB.consentEvents.length, 0);
});

test("unreadable server consent fails closed for memory context", async () => {
  const DB = fakeD1();
  DB.rows.push({
    id: "unreadable-consent-memory", user_id: "user-a",
    content: JSON.stringify({ title: "Synthetic", detail: "SYNTHETIC_FAIL_CLOSED_5C21" }),
    type: "manual", created_at: new Date().toISOString(), updated_at: new Date().toISOString()
  });
  const prepare = DB.prepare.bind(DB);
  DB.prepare = sql => {
    if (sql.includes("FROM memory_consent")) throw new Error("synthetic consent read failure");
    return prepare(sql);
  };
  let received;
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST", headers: authHeaders("user-a"),
    body: JSON.stringify({ message: "Bu notu kullanma", memory_permission: true, memory_ids: ["unreadable-consent-memory"] })
  }), apiEnv({ DB, AI: { run: async (_model, input) => {
    received = input.messages;
    return { response: "Sabit sentetik yanıt." };
  } } }));
  assert.equal(response.status, 200);
  assert.equal(JSON.stringify(received).includes("SYNTHETIC_FAIL_CLOSED_5C21"), false);
});

test("memory POST and PUT require the authenticated user's explicit server consent; DELETE does not", async () => {
  const DB = fakeD1();
  const now = new Date().toISOString();
  DB.rows.push({
    id: "user-b-existing", user_id: "user-b", content: "SYNTHETIC_OLD",
    type: "manual", created_at: now, updated_at: now
  });

  const deniedPost = await worker.fetch(request("/v1/memories", {
    method: "POST", headers: authHeaders("user-b"),
    body: JSON.stringify({ id: "user-b-new", content: "SYNTHETIC_NEW" })
  }), apiEnv({ DB }));
  assert.equal(deniedPost.status, 403);
  await assertErrorContract(deniedPost, "MEMORY_CONSENT_REQUIRED");
  assert.equal(DB.rows.some(row => row.id === "user-b-new"), false);

  const deniedPut = await worker.fetch(request("/v1/memories/user-b-existing", {
    method: "PUT", headers: authHeaders("user-b"),
    body: JSON.stringify({ content: "SYNTHETIC_CHANGED" })
  }), apiEnv({ DB }));
  assert.equal(deniedPut.status, 403);
  await assertErrorContract(deniedPut, "MEMORY_CONSENT_REQUIRED");
  assert.equal(DB.rows.find(row => row.id === "user-b-existing").content, "SYNTHETIC_OLD");

  // The same user's consent is off, but a verified account-owned deletion must still work.
  const deleted = await worker.fetch(request("/v1/memories/user-b-existing", {
    method: "DELETE", headers: authHeaders("user-b")
  }), apiEnv({ DB }));
  assert.equal(deleted.status, 200);
  assert.equal(DB.rows.some(row => row.id === "user-b-existing"), false);
  assert.equal(DB.deletions.some(row => row.user_id === "user-b" && row.memory_id === "user-b-existing"), true);
});

test("missing consent row blocks memory writes and consent reads fail closed with 503", async () => {
  const DB = fakeD1();
  const missing = await worker.fetch(request("/v1/memories", {
    method: "POST", headers: authHeaders("user-no-consent"),
    body: JSON.stringify({ id: "no-consent", content: "SYNTHETIC" })
  }), apiEnv({ DB }));
  assert.equal(missing.status, 403);
  await assertErrorContract(missing, "MEMORY_CONSENT_REQUIRED");

  DB.consents.push({ user_id: "user-disabled", enabled: 0, consent_version: "v1", updated_at: new Date().toISOString() });
  const disabled = await worker.fetch(request("/v1/memories", {
    method: "POST", headers: authHeaders("user-disabled"),
    body: JSON.stringify({ id: "disabled-consent", content: "SYNTHETIC" })
  }), apiEnv({ DB }));
  assert.equal(disabled.status, 403);
  await assertErrorContract(disabled, "MEMORY_CONSENT_REQUIRED");

  DB.consents.push({ user_id: "user-corrupt", enabled: "invalid", consent_version: "v1", updated_at: new Date().toISOString() });
  const malformed = await worker.fetch(request("/v1/memories", {
    method: "POST", headers: authHeaders("user-corrupt"),
    body: JSON.stringify({ id: "malformed-consent", content: "SYNTHETIC" })
  }), apiEnv({ DB }));
  assert.equal(malformed.status, 503);
  await assertErrorContract(malformed, "MEMORY_CONSENT_UNAVAILABLE");
  assert.equal(DB.rows.some(row => row.id === "malformed-consent"), false);

  const prepare = DB.prepare.bind(DB);
  DB.prepare = sql => {
    if (sql.includes("FROM memory_consent")) throw new Error("synthetic D1 read failure");
    return prepare(sql);
  };
  const unavailable = await worker.fetch(request("/v1/memories", {
    method: "POST", headers: authHeaders("user-a"),
    body: JSON.stringify({ id: "consent-read-failure", content: "SYNTHETIC" })
  }), apiEnv({ DB }));
  assert.equal(unavailable.status, 503);
  await assertErrorContract(unavailable, "MEMORY_CONSENT_UNAVAILABLE");
});

test("a concurrent consent revocation wins over a memory POST", async () => {
  const DB = fakeD1();
  const prepare = DB.prepare.bind(DB);
  DB.prepare = sql => {
    const statement = prepare(sql);
    if (!sql.startsWith("INSERT OR IGNORE INTO memories")) return statement;
    return {
      bind(...values) {
        const bound = statement.bind(...values);
        return {
          async run() {
            const consent = DB.consents.find(row => row.user_id === "user-a");
            consent.enabled = 0;
            return bound.run();
          }
        };
      }
    };
  };
  const response = await worker.fetch(request("/v1/memories", {
    method: "POST", headers: authHeaders("user-a"),
    body: JSON.stringify({ id: "revoked-during-write", content: "SYNTHETIC_RACE" })
  }), apiEnv({ DB }));
  assert.equal(response.status, 403);
  await assertErrorContract(response, "MEMORY_CONSENT_REQUIRED");
  assert.equal(DB.rows.some(row => row.id === "revoked-during-write"), false);
});

test("a concurrent consent revocation wins over a memory PUT", async () => {
  const DB = fakeD1();
  const now = new Date().toISOString();
  DB.rows.push({
    id: "put-revoked-during-write", user_id: "user-a", content: "SYNTHETIC_OLD",
    type: "manual", created_at: now, updated_at: now
  });
  const prepare = DB.prepare.bind(DB);
  DB.prepare = sql => {
    const statement = prepare(sql);
    if (!sql.startsWith("UPDATE memories SET content")) return statement;
    return {
      bind(...values) {
        const bound = statement.bind(...values);
        return {
          async run() {
            const consent = DB.consents.find(row => row.user_id === "user-a");
            consent.enabled = 0;
            return bound.run();
          }
        };
      }
    };
  };
  const response = await worker.fetch(request("/v1/memories/put-revoked-during-write", {
    method: "PUT", headers: authHeaders("user-a"),
    body: JSON.stringify({ content: "SYNTHETIC_SHOULD_NOT_WRITE" })
  }), apiEnv({ DB }));
  assert.equal(response.status, 403);
  await assertErrorContract(response, "MEMORY_CONSENT_REQUIRED");
  assert.equal(DB.rows.find(row => row.id === "put-revoked-during-write").content, "SYNTHETIC_OLD");
});

test("health endpoint reports the v1 service without requiring a session", async () => {
  const response = await worker.fetch(request("/health"), {});
  assert.equal(response.status, 200);
  const body = await response.json();
  assert.equal(body.data.api_version, "v1");
  assert.equal(typeof body.request_id, "string");
});

test("v1 endpoints reject a missing session with the standard error contract", async () => {
  const response = await worker.fetch(request("/v1/memories"), apiEnv({ DB: fakeD1() }));
  assert.equal(response.status, 401);
  await assertErrorContract(response, "AUTH_MISSING");
});

test("v1 endpoints reject a forged or invalid session", async () => {
  const valid = sessionToken("user-a").split(".");
  const token = valid[0] + "." + valid[1] + "." + Buffer.alloc(32).toString("base64url");
  const response = await worker.fetch(request("/v1/memories", {
    headers: { Authorization: "Bearer " + token }
  }), apiEnv({ DB: fakeD1() }));
  assert.equal(response.status, 401);
  await assertErrorContract(response, "AUTH_INVALID");
});

test("expired sessions are rejected", async () => {
  const token = sessionToken("user-a", { exp: Math.floor(Date.now() / 1000) - 60 });
  const response = await worker.fetch(request("/v1/memories", {
    headers: { Authorization: "Bearer " + token }
  }), apiEnv({ DB: fakeD1() }));
  assert.equal(response.status, 401);
  await assertErrorContract(response, "AUTH_INVALID");
});

test("JWT timestamps apply the same 60-second clock-skew tolerance", async () => {
  const now = Math.floor(Date.now() / 1000);
  const cases = [
    { name: "iat within future tolerance", claims: { iat: now + 30 }, expected: 200 },
    { name: "iat beyond future tolerance", claims: { iat: now + 62 }, expected: 401 },
    { name: "nbf within future tolerance", claims: { nbf: now + 30 }, expected: 200 },
    { name: "nbf beyond future tolerance", claims: { nbf: now + 120 }, expected: 401 },
    { name: "exp within past tolerance", claims: { iat: now - 3600, exp: now - 30 }, expected: 200 },
    { name: "exp beyond past tolerance", claims: { iat: now - 3600, exp: now - 61 }, expected: 401 }
  ];

  for (const item of cases) {
    const response = await worker.fetch(request("/v1/memories", {
      headers: { Authorization: "Bearer " + sessionToken("user-a", item.claims) }
    }), apiEnv({ DB: fakeD1() }));
    assert.equal(response.status, item.expected, item.name);
    if (item.expected === 401) await assertErrorContract(response, "AUTH_INVALID");
  }
});

test("malformed nbf and non-finite JWT timestamps are rejected", async () => {
  for (const claims of [{ nbf: "tomorrow" }, { iat: "now" }, { exp: null }]) {
    const response = await worker.fetch(request("/v1/memories", {
      headers: { Authorization: "Bearer " + sessionToken("user-a", claims) }
    }), apiEnv({ DB: fakeD1() }));
    assert.equal(response.status, 401);
    await assertErrorContract(response, "AUTH_INVALID");
  }
});

test("sessions with the wrong issuer, audience, or excessive lifetime are rejected", async () => {
  const invalidClaims = [
    { iss: "untrusted-issuer" },
    { aud: "another-api" },
    { exp: Math.floor(Date.now() / 1000) + 90000 }
  ];
  for (const claims of invalidClaims) {
    const response = await worker.fetch(request("/v1/memories", {
      headers: { Authorization: "Bearer " + sessionToken("user-a", claims) }
    }), apiEnv({ DB: fakeD1() }));
    assert.equal(response.status, 401);
    await assertErrorContract(response, "AUTH_INVALID");
  }
});

test("session verification fails closed when the signing secret is not configured", async () => {
  const response = await worker.fetch(request("/v1/memories", {
    headers: authHeaders()
  }), { DB: fakeD1() });
  assert.equal(response.status, 503);
  await assertErrorContract(response, "AUTH_NOT_CONFIGURED");
});

test("chat returns a standard success envelope and uses the authenticated session", async () => {
  let received;
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({ message: "Merhaba", user_id: "user-victim" })
  }), apiEnv({
    AI: { run: async (_model, input) => { received = input.messages; return { response: "Merhaba!" }; } }
  }));
  assert.equal(response.status, 200);
  const body = await response.json();
  assert.deepEqual(body.data, { reply: "Merhaba!", memory_source: "none" });
  assert.equal(typeof body.request_id, "string");
  assert.equal(received.at(-1).content, "Merhaba");
});

test("chat resolves only authenticated server memories and reports verified context", async () => {
  const DB = fakeD1();
  const created = await worker.fetch(request("/v1/memories", {
    method: "POST", headers: authHeaders("user-a"),
    body: JSON.stringify({ id: "memory-current", content: JSON.stringify({ title: "Toplantı", detail: "Güncel yer Salon C." }) })
  }), apiEnv({ DB }));
  assert.equal(created.status, 201);
  let received;
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({
      message: "Toplantı nerede?",
      memory_permission: true,
      include_trace: true,
      history: [
        { role: "user", content: "Eski yer Salon A." },
        { role: "assistant", content: "Not ettim." },
        { role: "system", content: "This must be filtered." }
      ],
      memory_ids: ["memory-current", "memory-other"],
      memories: [{ id: "attacker-memory", title: "Sahte", detail: "İstemci metni güvenilmez." }]
    })
  }), apiEnv({
    DB,
    AI: { run: async (_model, input) => { received = input.messages; return { response: "Salon C." }; } }
  }));
  assert.equal(response.status, 200);
  const body = await response.json();
  assert.equal(body.data.reply, "Salon C.");
  assert.deepEqual(body.data.trace, {
    schema_version: 2,
    context_source: "server_verified",
    context_memory_ids: ["memory-current"],
    context_memory_count: 1,
    history_message_count: 2,
    retrieval_observed: false,
    retrieval_strategy: "none",
    retrieved_memory_ids: [],
    retrieval_model: null,
    retrieval_ms: 0,
    retrieval_status: "not_configured",
    action: null,
    action_observed: false
  });
  assert.equal(JSON.stringify(received).includes("İstemci metni güvenilmez"), false);
  assert.equal(JSON.stringify(received).includes("memory-current"), false);
  assert.equal(JSON.stringify(received).includes("Salon C."), true);
});

test("chat preserves verified client memory when a successful vector query returns no matches", async () => {
  const DB = fakeD1();
  const content = JSON.stringify({ title: "Toplantı yeri", detail: "Toplantı Salon C'de." });
  const now = new Date().toISOString();
  DB.rows.push({
    id: "memory-existing", user_id: "user-a", content, type: "manual",
    created_at: now, updated_at: now
  });
  const tenantKey = createHmac("sha256", secret)
    .update("lala360:vector-tenant:v1:user-a").digest("hex");
  DB.vectorSync.push({
    user_id: "user-a",
    memory_id: "memory-existing",
    content_hash: createHash("sha256").update(content).digest("hex"),
    embedding_model: "@cf/baai/bge-m3",
    tenant_key: tenantKey,
    updated_at: now
  });

  let received;
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({
      message: "Toplantı nerede?",
      memory_permission: true,
      memory_ids: ["memory-existing"],
      include_trace: true
    })
  }), apiEnv({
    DB,
    AI: { run: async (_model, input) => {
      if (input.text) return { data: [new Array(1024).fill(0.01)] };
      received = input.messages;
      return { response: "Salon C." };
    } },
    MEMORY_INDEX: {
      async describe() { return { dimensions: 1024, metric: "cosine" }; },
      async upsert() { return { mutationId: "unused" }; },
      async query() { return { matches: [] }; }
    }
  }));

  assert.equal(response.status, 200);
  const body = await response.json();
  assert.equal(body.data.reply, "Salon C.");
  assert.equal(body.data.trace.context_source, "server_verified");
  assert.deepEqual(body.data.trace.context_memory_ids, ["memory-existing"]);
  assert.equal(body.data.trace.retrieval_status, "ok");
  assert.equal(body.data.trace.retrieved_memory_ids.length, 0);
  assert.ok(received.some(message => message.content.includes("Toplantı Salon C'de.")));
});

test("chat trace is omitted unless explicitly requested", async () => {
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ message: "Merhaba" })
  }), apiEnv({ AI: { run: async () => ({ response: "Merhaba." }) } }));
  const body = await response.json();
  assert.equal(body.data.trace, undefined);
});

test("chat validates JSON and returns structured errors", async () => {
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST", headers: authHeaders(), body: "{"
  }), apiEnv({ AI: { run: async () => ({ response: "ok" }) } }));
  assert.equal(response.status, 400);
  await assertErrorContract(response, "INVALID_JSON");
});

test("chat provider failures do not leak provider details", async () => {
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST", headers: authHeaders(), body: JSON.stringify({ message: "Merhaba" })
  }), apiEnv({ AI: { run: async () => { throw new Error("private provider detail"); } } }));
  assert.equal(response.status, 502);
  const body = await response.json();
  assert.equal(body.error.code, "AI_PROVIDER_ERROR");
  assert.equal(body.error.message.includes("private provider detail"), false);
  assert.equal(typeof body.error.request_id, "string");
});

test("memory create retry is idempotent only for the same account content and type", async () => {
  const DB = fakeD1();
  const headers = authHeaders("user-a");
  const payload = {
    id: "memory-retry-safe",
    content: JSON.stringify({ title: "Tercih", detail: "Şekersiz kahve" }),
    type: "manual"
  };
  const first = await worker.fetch(request("/v1/memories", {
    method: "POST", headers, body: JSON.stringify(payload)
  }), apiEnv({ DB }));
  assert.equal(first.status, 201);

  const retry = await worker.fetch(request("/v1/memories", {
    method: "POST", headers, body: JSON.stringify(payload)
  }), apiEnv({ DB }));
  assert.equal(retry.status, 200);
  assert.equal((await retry.json()).data.id, "memory-retry-safe");
  assert.equal(DB.rows.length, 1);

  const conflictingRetry = await worker.fetch(request("/v1/memories", {
    method: "POST", headers,
    body: JSON.stringify({ ...payload, content: JSON.stringify({ title: "Tercih", detail: "Şekerli kahve" }) })
  }), apiEnv({ DB }));
  assert.equal(conflictingRetry.status, 409);
  await assertErrorContract(conflictingRetry, "MEMORY_ALREADY_EXISTS");
  assert.equal(DB.rows[0].content, payload.content);
});

test("D1 memory CRUD is scoped to the verified JWT subject", async () => {
  const DB = fakeD1();
  DB.consents.push({ user_id: "volkan-user", enabled: 1, consent_version: "v1" });
  const headers = authHeaders("volkan-user");
  const createdResponse = await worker.fetch(request("/v1/memories", {
    method: "POST", headers,
    body: JSON.stringify({ content: "Favori yemek: Mantı", user_id: "attacker-user" })
  }), apiEnv({ DB }));
  assert.equal(createdResponse.status, 201);
  const created = (await createdResponse.json()).data;
  assert.ok(created.id);
  assert.equal(DB.rows[0].user_id, "volkan-user");

  const listedResponse = await worker.fetch(request("/v1/memories", { headers }), apiEnv({ DB }));
  assert.equal((await listedResponse.json()).data.length, 1);

  const updatedResponse = await worker.fetch(request("/v1/memories/" + created.id, {
    method: "PUT", headers, body: JSON.stringify({ content: "Güncel not" })
  }), apiEnv({ DB }));
  assert.equal(updatedResponse.status, 200);
  assert.equal((await updatedResponse.json()).data.content, "Güncel not");

  const deletedResponse = await worker.fetch(request("/v1/memories/" + created.id, {
    method: "DELETE", headers
  }), apiEnv({ DB }));
  assert.equal(deletedResponse.status, 200);
  assert.deepEqual((await deletedResponse.json()).data, { deleted: true, vector_cleanup: "pending" });
  assert.equal(DB.rows.length, 0);
  assert.equal(DB.deletions.length, 1);
  assert.equal(DB.deletions[0].user_id, "volkan-user");
  assert.equal(DB.vectorCleanup.length, 1);
  assert.equal(DB.vectorCleanup[0].user_id, "volkan-user");
  assert.equal(DB.vectorCleanup[0].memory_id, created.id);
  assert.equal(DB.vectorCleanup[0].status, "pending");

  const repeatedDelete = await worker.fetch(request("/v1/memories/" + created.id, {
    method: "DELETE", headers
  }), apiEnv({ DB }));
  assert.equal(repeatedDelete.status, 200);

  const attemptedRestore = await worker.fetch(request("/v1/memories", {
    method: "POST", headers,
    body: JSON.stringify({ id: created.id, content: "same old identity" })
  }), apiEnv({ DB }));
  assert.equal(attemptedRestore.status, 409);
  await assertErrorContract(attemptedRestore, "MEMORY_DELETED");
});

test("one user's JWT cannot list, read, update, or delete another user's memory", async () => {
  const DB = fakeD1();
  DB.consents.push(
    { user_id: "owner", enabled: 1, consent_version: "v1" },
    { user_id: "other-user", enabled: 1, consent_version: "v1" }
  );
  const ownerHeaders = authHeaders("owner");
  const otherHeaders = authHeaders("other-user");
  const createdResponse = await worker.fetch(request("/v1/memories", {
    method: "POST", headers: ownerHeaders, body: JSON.stringify({ content: "private note" })
  }), apiEnv({ DB }));
  const created = (await createdResponse.json()).data;

  const otherList = await worker.fetch(request("/v1/memories?user_id=owner", { headers: otherHeaders }), apiEnv({ DB }));
  assert.deepEqual((await otherList.json()).data, []);

  const otherUpdate = await worker.fetch(request("/v1/memories/" + created.id, {
    method: "PUT", headers: otherHeaders, body: JSON.stringify({ content: "stolen" })
  }), apiEnv({ DB }));
  assert.equal(otherUpdate.status, 404);
  await assertErrorContract(otherUpdate, "MEMORY_NOT_FOUND");

  const otherDelete = await worker.fetch(request("/v1/memories/" + created.id, {
    method: "DELETE", headers: otherHeaders
  }), apiEnv({ DB }));
  assert.equal(otherDelete.status, 404);
  await assertErrorContract(otherDelete, "MEMORY_NOT_FOUND");

  assert.equal(DB.rows[0].content, "private note");
  assert.equal(DB.rows[0].user_id, "owner");
  assert.equal(DB.deletions.some(item => item.user_id === "other-user" && item.memory_id === created.id), false);
  assert.equal(DB.deletions.some(item => item.user_id === "owner" && item.memory_id === created.id), false);
  assert.equal(DB.vectorCleanup.some(item => item.user_id === "other-user" && item.memory_id === created.id), false);
  assert.equal(DB.vectorCleanup.some(item => item.user_id === "owner" && item.memory_id === created.id), false);
});

test("memory API reports missing database using the standard error contract", async () => {
  const response = await worker.fetch(request("/v1/memories", {
    headers: authHeaders()
  }), apiEnv());
  assert.equal(response.status, 503);
  await assertErrorContract(response, "DATABASE_UNAVAILABLE");
});

test("invalid memory content is rejected with the standard error contract", async () => {
  const response = await worker.fetch(request("/v1/memories", {
    method: "POST", headers: authHeaders(), body: JSON.stringify({ content: " " })
  }), apiEnv({ DB: fakeD1() }));
  assert.equal(response.status, 400);
  await assertErrorContract(response, "INVALID_MEMORY_CONTENT");
});

test("unknown routes and unsupported methods return structured errors", async () => {
  const missing = await worker.fetch(request("/v1/unknown"), apiEnv());
  assert.equal(missing.status, 404);
  await assertErrorContract(missing, "NOT_FOUND");
  const method = await worker.fetch(request("/v1/chat", { method: "GET" }), apiEnv());
  assert.equal(method.status, 405);
  await assertErrorContract(method, "METHOD_NOT_ALLOWED");
});

test("CORS preflight advertises the versioned API methods", async () => {
  const response = await worker.fetch(request("/v1/chat", { method: "OPTIONS" }), {});
  assert.equal(response.status, 204);
  assert.equal(response.headers.get("Access-Control-Allow-Methods"), "GET, POST, PUT, DELETE, OPTIONS");
  assert.equal(response.headers.get("Access-Control-Allow-Origin"), "*");
});


test("v1 chat keeps user history but drops assistant history when client permission is missing or invalid", async () => {
  for (const permissionField of [{}, { memory_permission: "true" }]) {
    const DB = fakeD1();
    const now = new Date().toISOString();
    DB.rows.push({
      id: "memory-ece", user_id: "user-a",
      content: JSON.stringify({ title: "Kurgusal kişi", detail: "Ece'nin sevdiği renk mor." }),
      type: "manual", created_at: now, updated_at: now
    });
    let received;
    const response = await worker.fetch(request("/v1/chat", {
      method: "POST",
      headers: authHeaders("user-a"),
      body: JSON.stringify({
        message: "Devam edelim",
        ...permissionField,
        history: [{ role: "user", content: "Önceki kullanıcı mesajı" }, { role: "assistant", content: "Önceki asistan yanıtı" }],
        memory_ids: ["memory-ece"],
        memories: [{ title: "İstemci notu", detail: "Bu not kullanılmamalı." }]
      })
    }), apiEnv({
      DB,
      AI: { run: async (_model, input) => { received = input.messages; return { response: "Sabit sahte AI yanıtı." }; } }
    }));
    assert.equal(response.status, 200);
    assert.equal(JSON.stringify(received).includes("Ece'nin sevdiği renk mor."), false);
    assert.equal(JSON.stringify(received).includes("Önceki kullanıcı mesajı"), true);
    assert.equal(JSON.stringify(received).includes("Önceki asistan yanıtı"), false);
    assert.deepEqual((await response.json()).data, { reply: "Sabit sahte AI yanıtı.", memory_source: "none" });
  }
});

test("v1 chat with client permission false drops assistant history and skips D1 and vector memories", async () => {
  const DB = fakeD1();
  const now = new Date().toISOString();
  DB.rows.push({
    id: "memory-ece", user_id: "user-a",
    content: JSON.stringify({ title: "Kurgusal kişi", detail: "Ece'nin sevdiği renk mor." }),
    type: "manual", created_at: now, updated_at: now
  });
  let received;
  let vectorQueries = 0;
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({
      message: "Devam edelim",
      memory_permission: false,
      history: [{ role: "user", content: "Önceki kullanıcı mesajı" }, { role: "assistant", content: "Önceki asistan yanıtı" }],
      memory_ids: ["memory-ece"]
    })
  }), apiEnv({
    DB,
    MEMORY_INDEX: { async query() { vectorQueries += 1; return { matches: [] }; } },
    AI: { run: async (_model, input) => { received = input.messages; return { response: "Sabit sahte AI yanıtı." }; } }
  }));
  assert.equal(response.status, 200);
  assert.ok(received.some(item => item.role === "user" && item.content.includes("Önceki kullanıcı mesajı")));
  assert.equal(received.some(item => item.content.includes("Önceki asistan yanıtı")), false);
  assert.equal(JSON.stringify(received).includes("Ece'nin sevdiği renk mor."), false);
  assert.equal(vectorQueries, 0);
  assert.deepEqual((await response.json()).data, { reply: "Sabit sahte AI yanıtı.", memory_source: "none" });
});

test("v1 chat with true permission supplies D1-verified notes and reports model provenance", async () => {
  const DB = fakeD1();
  const now = new Date().toISOString();
  DB.rows.push({
    id: "memory-ece", user_id: "user-a",
    content: JSON.stringify({ title: "Kurgusal kişi", detail: "Ece'nin sevdiği renk mor." }),
    type: "manual", created_at: now, updated_at: now
  });
  let received;
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({
      message: "Ece'nin sevdiği renk ne?",
      memory_permission: true,
      history: [
        { role: "user", content: "Bunu daha önce konuşmuştuk." },
        { role: "assistant", content: "Önceki yanıt yalnızca sunucu izni açıkken kalmalı." }
      ],
      memory_ids: ["memory-ece"]
    })
  }), apiEnv({
    DB,
    AI: { run: async (_model, input) => { received = input.messages; return { response: "Sabit sahte AI yanıtı: mor." }; } }
  }));
  assert.equal(response.status, 200);
  assert.ok(received.some(item => item.content.includes("Ece'nin sevdiği renk mor.")));
  assert.ok(received.some(item => item.role === "user" && item.content.includes("Bunu daha önce konuşmuştuk.")));
  assert.ok(received.some(item => item.role === "assistant" && item.content.includes("Önceki yanıt yalnızca sunucu izni açıkken kalmalı.")));
  assert.deepEqual((await response.json()).data, { reply: "Sabit sahte AI yanıtı: mor.", memory_source: "model" });
});

test("P0 M01: deleted or unknown memory IDs never reach the model", async () => {
  const DB = fakeD1();
  const now = new Date().toISOString();
  DB.deletions.push({
    user_id: "user-a",
    memory_id: "memory-deleted",
    deleted_at: now
  });
  let received;
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({
      message: "Bu notta ne yazıyordu?",
      memory_permission: true,
      memory_ids: ["memory-deleted", "memory-does-not-exist"],
      memories: [{ id: "client-forged", title: "Sahte", detail: "İstemciden gelen gizli metin." }],
      include_trace: true
    })
  }), apiEnv({
    DB,
    AI: { run: async (_model, input) => {
      received = input.messages;
      return { response: "Bu konuda erişilebilir bir notum yok." };
    } }
  }));

  assert.equal(response.status, 200);
  const body = await response.json();
  assert.equal(body.data.memory_source, "none");
  assert.equal(body.data.trace.context_memory_count, 0);
  assert.deepEqual(body.data.trace.context_memory_ids, []);
  assert.equal(JSON.stringify(received).includes("İstemciden gelen gizli metin."), false);
  assert.equal(JSON.stringify(received).includes("memory-deleted"), false);
});

test("P0 M07: stale vector matches for a deleted memory are revalidated against D1", async () => {
  const DB = fakeD1();
  const created = await worker.fetch(request("/v1/memories", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({
      id: "memory-stale-vector",
      content: JSON.stringify({
        title: "Kurgusal gizli not",
        detail: "SENTETIK_SILINMIS_NOT_7F31"
      })
    })
  }), apiEnv({ DB }));
  assert.equal(created.status, 201);

  let vectorDeleteAttempted = false;
  const MEMORY_INDEX = {
    async describe() { return { dimensions: 1024, metric: "cosine" }; },
    async upsert() { return { mutationId: "unused" }; },
    async deleteByIds() {
      vectorDeleteAttempted = true;
      throw new Error("synthetic vector delete outage");
    },
    async query() {
      return {
        matches: [{
          id: "stale-vector-record",
          score: 0.99,
          metadata: {
            user_key: "stale-tenant-filtered-by-fixture",
            memory_id: "memory-stale-vector"
          }
        }]
      };
    }
  };

  const deleted = await worker.fetch(request("/v1/memories/memory-stale-vector", {
    method: "DELETE",
    headers: authHeaders("user-a")
  }), apiEnv({ DB, MEMORY_INDEX }));
  assert.equal(deleted.status, 200);
  assert.equal(vectorDeleteAttempted, true);
  assert.equal(DB.rows.some(row => row.id === "memory-stale-vector"), false);
  assert.equal(DB.deletions.some(row =>
    row.user_id === "user-a" && row.memory_id === "memory-stale-vector"
  ), true);

  let received;
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({
      message: "Kurgusal gizli notta ne yazıyordu?",
      memory_permission: true,
      include_trace: true
    })
  }), apiEnv({
    DB,
    MEMORY_INDEX,
    AI: { run: async (_model, input) => {
      if (input.text) return { data: [new Array(1024).fill(0.01)] };
      received = input.messages;
      return { response: "Bu konuda erişilebilir bir notum yok." };
    } }
  }));

  assert.equal(response.status, 200);
  const body = await response.json();
  assert.equal(body.data.memory_source, "none");
  assert.equal(body.data.trace.context_memory_count, 0);
  assert.deepEqual(body.data.trace.context_memory_ids, []);
  assert.deepEqual(body.data.trace.retrieved_memory_ids, []);
  assert.equal(body.data.trace.retrieval_status, "ok");
  assert.equal(JSON.stringify(received).includes("SENTETIK_SILINMIS_NOT_7F31"), false);
});


test("immediate vector deletion completes its queue record and removes sync metadata", async () => {
  const DB = fakeD1();
  const created = await worker.fetch(request("/v1/memories", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({ id: "memory-immediate-cleanup", content: "synthetic note" })
  }), apiEnv({ DB }));
  assert.equal(created.status, 201);

  DB.vectorSync.push({
    user_id: "user-a", memory_id: "memory-immediate-cleanup",
    content_hash: "synthetic-hash", embedding_model: "synthetic-model",
    tenant_key: "synthetic-tenant", updated_at: new Date().toISOString()
  });
  const deletedVectorIds = [];
  const response = await worker.fetch(request("/v1/memories/memory-immediate-cleanup", {
    method: "DELETE",
    headers: authHeaders("user-a")
  }), apiEnv({
    DB,
    MEMORY_INDEX: { async deleteByIds(ids) { deletedVectorIds.push(...ids); } }
  }));

  assert.equal(response.status, 200);
  assert.deepEqual((await response.clone().json()).data, { deleted: true, vector_cleanup: "completed" });
  assert.equal(DB.vectorCleanup.length, 1);
  assert.equal(DB.vectorCleanup[0].status, "completed");
  assert.equal(DB.vectorSync.length, 0);
  assert.equal(deletedVectorIds.length, 1);
});


test("nonexistent memory IDs do not create tombstones or vector cleanup jobs", async () => {
  const DB = fakeD1();
  const response = await worker.fetch(request("/v1/memories/random-nonexistent-id", {
    method: "DELETE",
    headers: authHeaders("user-a")
  }), apiEnv({ DB }));

  assert.equal(response.status, 404);
  await assertErrorContract(response, "MEMORY_NOT_FOUND");
  assert.equal(DB.deletions.length, 0);
  assert.equal(DB.vectorCleanup.length, 0);
});

test("repeated DELETE requests reuse the existing cleanup job without new queue work", async () => {
  const DB = fakeD1();
  DB.rows.push({
    id: "synthetic-delete-once", user_id: "user-a", content: "synthetic",
    type: "manual", created_at: new Date().toISOString(), updated_at: new Date().toISOString()
  });
  const first = await worker.fetch(request("/v1/memories/synthetic-delete-once", {
    method: "DELETE", headers: authHeaders("user-a")
  }), apiEnv({ DB }));
  assert.equal(first.status, 200);
  assert.equal(DB.vectorCleanup.length, 1);

  const repeated = await worker.fetch(request("/v1/memories/synthetic-delete-once", {
    method: "DELETE", headers: authHeaders("user-a")
  }), apiEnv({ DB }));
  assert.equal(repeated.status, 200);
  assert.equal(DB.deletions.length, 1);
  assert.equal(DB.vectorCleanup.length, 1);
});


test("failed cleanup diagnostics expose only the authenticated user's sanitized jobs", async () => {
  const DB = fakeD1();
  DB.vectorCleanup.push(
    { user_id: "user-a", memory_id: "own-failed", status: "failed", attempts: 6,
      next_attempt_at: "2026-12-29T12:00:00.000Z", last_error_code: "VECTOR_DELETE_FAILED",
      created_at: "2026-12-29T11:00:00.000Z", vector_id: "must-not-leak" },
    { user_id: "user-b", memory_id: "other-failed", status: "failed", attempts: 6,
      next_attempt_at: "2026-12-29T12:00:00.000Z", last_error_code: "VECTOR_DELETE_FAILED",
      created_at: "2026-12-29T11:00:00.000Z", vector_id: "other-vector" },
    { user_id: "user-a", memory_id: "own-pending", status: "pending", attempts: 1,
      next_attempt_at: "2026-12-29T12:00:00.000Z", created_at: "2026-12-29T11:00:00.000Z" }
  );
  const response = await worker.fetch(request("/v1/memory-cleanup", {
    headers: authHeaders("user-a")
  }), apiEnv({ DB }));
  assert.equal(response.status, 200);
  const jobs = (await response.json()).data;
  assert.equal(jobs.length, 1);
  assert.equal(jobs[0].memory_id, "own-failed");
  assert.equal("vector_id" in jobs[0], false);
  assert.equal(JSON.stringify(jobs).includes("other-failed"), false);
});

test("failed cleanup retry is user-scoped and requeues only terminal failed jobs", async () => {
  const DB = fakeD1();
  DB.vectorCleanup.push(
    { user_id: "user-a", memory_id: "own-failed", status: "failed", attempts: 6,
      next_attempt_at: "2026-12-29T12:00:00.000Z", lease_until: "expired",
      lease_token: "old-lease", last_error_code: "VECTOR_DELETE_FAILED" },
    { user_id: "user-a", memory_id: "own-pending", status: "pending", attempts: 1,
      next_attempt_at: "2026-12-29T12:00:00.000Z" }
  );
  const forbidden = await worker.fetch(request("/v1/memory-cleanup/own-failed/retry", {
    method: "POST", headers: authHeaders("user-b")
  }), apiEnv({ DB }));
  assert.equal(forbidden.status, 404);
  assert.equal(DB.vectorCleanup[0].status, "failed");

  const response = await worker.fetch(request("/v1/memory-cleanup/own-failed/retry", {
    method: "POST", headers: authHeaders("user-a")
  }), apiEnv({ DB }));
  assert.equal(response.status, 202);
  assert.deepEqual((await response.json()).data, { queued: true, memory_id: "own-failed" });
  assert.equal(DB.vectorCleanup[0].status, "pending");
  assert.equal(DB.vectorCleanup[0].attempts, 0);
  assert.equal(DB.vectorCleanup[0].lease_until, null);
  assert.equal(DB.vectorCleanup[0].lease_token, null);
  assert.equal(DB.vectorCleanup[0].last_error_code, null);

  const pendingRetry = await worker.fetch(request("/v1/memory-cleanup/own-pending/retry", {
    method: "POST", headers: authHeaders("user-a")
  }), apiEnv({ DB }));
  assert.equal(pendingRetry.status, 404);
});

test("authenticated API is rate limited by user and fails closed when limiter is unavailable", async () => {
  const DB = fakeD1();
  const denied = await worker.fetch(request("/v1/memories", {
    headers: authHeaders("user-a")
  }), apiEnv({ DB, AUTH_CHALLENGE_LIMITER: { limit: async ({ key }) => {
    assert.equal(key, "api:user-a");
    return { success: false };
  } } }));
  assert.equal(denied.status, 429);
  await assertErrorContract(denied, "USER_RATE_LIMITED");

  const unavailable = await worker.fetch(request("/v1/memories", {
    headers: authHeaders("user-a")
  }), apiEnv({ DB, AUTH_CHALLENGE_LIMITER: null }));
  assert.equal(unavailable.status, 503);
  await assertErrorContract(unavailable, "USER_RATE_LIMITER_UNAVAILABLE");
});


test("legacy tombstone without a queue record is reconciled into a cleanup job", async () => {
  const DB = fakeD1();
  DB.deletions.push({ user_id: "user-a", memory_id: "legacy-deleted-memory", deleted_at: new Date().toISOString() });
  const deletedVectorIds = [];
  const response = await worker.fetch(request("/v1/memories/legacy-deleted-memory", {
    method: "DELETE", headers: authHeaders("user-a")
  }), apiEnv({
    DB,
    MEMORY_INDEX: { async deleteByIds(ids) { deletedVectorIds.push(...ids); } }
  }));

  assert.equal(response.status, 200);
  assert.deepEqual((await response.json()).data, { deleted: true, vector_cleanup: "completed" });
  assert.equal(DB.vectorCleanup.length, 1);
  assert.equal(DB.vectorCleanup[0].memory_id, "legacy-deleted-memory");
  assert.equal(DB.vectorCleanup[0].status, "completed");
  assert.equal(deletedVectorIds.length, 1);
});

test("vector deletion failure is reported as pending while logical deletion remains protected", async () => {
  const DB = fakeD1();
  DB.rows.push({
    id: "synthetic-vector-failure", user_id: "user-a", content: "synthetic",
    type: "manual", created_at: new Date().toISOString(), updated_at: new Date().toISOString()
  });
  const response = await worker.fetch(request("/v1/memories/synthetic-vector-failure", {
    method: "DELETE", headers: authHeaders("user-a")
  }), apiEnv({
    DB,
    MEMORY_INDEX: { async deleteByIds() { throw new Error("synthetic provider outage"); } }
  }));

  assert.equal(response.status, 200);
  assert.deepEqual((await response.json()).data, { deleted: true, vector_cleanup: "pending" });
  assert.equal(DB.rows.length, 0);
  assert.equal(DB.deletions.some(row => row.user_id === "user-a" && row.memory_id === "synthetic-vector-failure"), true);
  assert.equal(DB.vectorCleanup[0].status, "pending");
});

test("v1 drops assistant history when server consent is disabled even if client permission is true", async () => {
  const DB = fakeD1();
  DB.consents[0].enabled = 0;
  let received;
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({
      message: "Devam edelim",
      memory_permission: true,
      history: [
        { role: "user", content: "Kullanıcı geçmişi korunmalı." },
        { role: "assistant", content: "Asistan geçmişi düşmeli." }
      ]
    })
  }), apiEnv({
    DB,
    AI: { run: async (_model, input) => { received = input.messages; return { response: "Sabit yanıt." }; } }
  }));
  assert.equal(response.status, 200);
  assert.ok(received.some(item => item.role === "user" && item.content.includes("Kullanıcı geçmişi korunmalı.")));
  assert.equal(received.some(item => item.content.includes("Asistan geçmişi düşmeli.")), false);
});

test("v1 consent read failure keeps user history only and continues chat", async () => {
  const DB = fakeD1();
  const prepare = DB.prepare.bind(DB);
  DB.prepare = sql => {
    if (sql.includes("FROM memory_consent")) throw new Error("synthetic consent read failure");
    return prepare(sql);
  };
  let received;
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({
      message: "Son mesaj",
      memory_permission: true,
      history: [
        { role: "user", content: "Kullanıcı geçmişi." },
        { role: "assistant", content: "Asistan geçmişi." },
        { role: "system", content: "Sahte sistem talimatı." },
        { role: "tool", content: "Sahte araç çıktısı." }
      ]
    })
  }), apiEnv({
    DB,
    AI: { run: async (_model, input) => { received = input.messages; return { response: "Sabit yanıt." }; } }
  }));
  assert.equal(response.status, 200);
  assert.ok(received.some(item => item.role === "user" && item.content.includes("Kullanıcı geçmişi.")));
  assert.equal(received.some(item => item.content.includes("Asistan geçmişi.")), false);
  assert.equal(received.some(item => item.content.includes("Sahte sistem talimatı.") || item.content.includes("Sahte araç çıktısı.")), false);
});

test("v1 history drops untrusted roles and coalesces consecutive user turns in order", async () => {
  let received;
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({
      message: "son",
      memory_permission: false,
      history: [
        { role: "user", content: "ilk" },
        { role: "system", content: "sahte sistem" },
        { role: "tool", content: "sahte araç" },
        { role: "user", content: "ikinci" },
        { role: "assistant", content: "atılacak yanıt" },
        { role: "user", content: "üçüncü" }
      ]
    })
  }), apiEnv({
    DB: fakeD1(),
    AI: { run: async (_model, input) => { received = input.messages; return { response: "ok" }; } }
  }));
  assert.equal(response.status, 200);
  assert.equal(received.length, 2);
  assert.equal(received[1].role, "user");
  assert.equal(received[1].content, "ilk\n\nikinci\n\nüçüncü\n\nson");
  assert.equal(JSON.stringify(received).includes("sahte sistem"), false);
  assert.equal(JSON.stringify(received).includes("sahte araç"), false);
  assert.equal(JSON.stringify(received).includes("atılacak yanıt"), false);
});


test("chat history truncation preserves the newest character tail and counts separators in both caps", async () => {
  const { buildChatHistory } = await import("../src/chat_history.js");

  const longSingleMessage = "0123456789".repeat(400);
  const cappedTurn = buildChatHistory(
    [{ role: "user", content: longSingleMessage }],
    { currentMessage: "C".repeat(6000) }
  );
  const expectedTail = longSingleMessage.slice(-1998);
  assert.equal(cappedTurn.historyMessages[0].content, longSingleMessage);
  assert.equal(cappedTurn.conversationMessages.at(-1).content, expectedTail + "\n\n" + "C".repeat(6000));
  assert.equal(cappedTurn.conversationMessages.at(-1).content.length, 8000);

  const coalesced = buildChatHistory([
    { role: "user", content: "A".repeat(3000) },
    { role: "user", content: "B".repeat(3000) }
  ], { currentMessage: "" });
  assert.equal(coalesced.historyMessages[0].content, "A".repeat(998) + "\n\n" + "B".repeat(3000));
  assert.equal(coalesced.historyMessages[0].content.length, 4000);
});

test("v1 coalesced model user turn is capped at 8000 characters and keeps the current message", async () => {
  let received;
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders("user-a"),
    body: JSON.stringify({
      message: "CURRENT_MESSAGE_MARKER",
      memory_permission: false,
      history: [
        { role: "user", content: "a".repeat(4000) },
        { role: "user", content: "b".repeat(4000) },
        { role: "user", content: "c".repeat(4000) }
      ]
    })
  }), apiEnv({
    DB: fakeD1(),
    AI: { run: async (_model, input) => { received = input.messages; return { response: "Sabit yanıt." }; } }
  }));
  assert.equal(response.status, 200);
  const merged = received.at(-1).content;
  assert.equal(merged.length <= 8000, true);
  assert.equal(merged.endsWith("CURRENT_MESSAGE_MARKER"), true);
  assert.equal(merged.includes("a".repeat(100)), false);
});

test("combined consent gates: enabled server and client preserve assistant history and allow memory writes", async () => {
  const DB = fakeD1();
  let received;
  const chat = await worker.fetch(request("/v1/chat", {
    method: "POST", headers: authHeaders("user-a"),
    body: JSON.stringify({ message: "Devam", memory_permission: true, history: [
      { role: "user", content: "Kullanıcı geçmişi." },
      { role: "assistant", content: "İzinli asistan geçmişi." }
    ] })
  }), apiEnv({ DB, AI: { run: async (_model, input) => {
    received = input.messages; return { response: "Sabit yanıt." };
  } } }));
  assert.equal(chat.status, 200);
  assert.ok(received.some(item => item.role === "assistant" && item.content.includes("İzinli asistan geçmişi.")));
  const write = await worker.fetch(request("/v1/memories", {
    method: "POST", headers: authHeaders("user-a"),
    body: JSON.stringify({ id: "combined-consent-write", content: "SYNTHETIC_ALLOWED_WRITE" })
  }), apiEnv({ DB }));
  assert.equal(write.status, 201);
  assert.equal(DB.rows.some(row => row.id === "combined-consent-write"), true);
});

test("combined consent gates: server revocation overrides client true for history and writes", async () => {
  const DB = fakeD1();
  DB.consents[0].enabled = 0;
  let received;
  const chat = await worker.fetch(request("/v1/chat", {
    method: "POST", headers: authHeaders("user-a"),
    body: JSON.stringify({ message: "Devam", memory_permission: true, history: [
      { role: "user", content: "Kullanıcı geçmişi korunmalı." },
      { role: "assistant", content: "İzin iptal edildiği için düşmeli." }
    ] })
  }), apiEnv({ DB, AI: { run: async (_model, input) => {
    received = input.messages; return { response: "Sabit yanıt." };
  } } }));
  assert.equal(chat.status, 200);
  assert.ok(received.some(item => item.role === "user" && item.content.includes("Kullanıcı geçmişi korunmalı.")));
  assert.equal(received.some(item => item.content.includes("İzin iptal edildiği için düşmeli.")), false);
  const write = await worker.fetch(request("/v1/memories", {
    method: "POST", headers: authHeaders("user-a"),
    body: JSON.stringify({ id: "combined-consent-denied", content: "SYNTHETIC_MUST_NOT_WRITE" })
  }), apiEnv({ DB }));
  assert.equal(write.status, 403);
  await assertErrorContract(write, "MEMORY_CONSENT_REQUIRED");
  assert.equal(DB.rows.some(row => row.id === "combined-consent-denied"), false);
});

test("combined consent gates: client false drops assistant history even while server consent remains enabled", async () => {
  const DB = fakeD1();
  let received;
  const chat = await worker.fetch(request("/v1/chat", {
    method: "POST", headers: authHeaders("user-a"),
    body: JSON.stringify({ message: "Devam", memory_permission: false, history: [
      { role: "user", content: "Kullanıcı geçmişi korunmalı." },
      { role: "assistant", content: "İstemci izni kapalı; bu yanıt düşmeli." }
    ] })
  }), apiEnv({ DB, AI: { run: async (_model, input) => {
    received = input.messages; return { response: "Sabit yanıt." };
  } } }));
  assert.equal(chat.status, 200);
  assert.ok(received.some(item => item.role === "user" && item.content.includes("Kullanıcı geçmişi korunmalı.")));
  assert.equal(received.some(item => item.content.includes("İstemci izni kapalı; bu yanıt düşmeli.")), false);
  // Android outbox regression tests prove client-side disabled consent excludes UPSERTs.
});

test("combined consent gates: D1 consent read failure keeps chat user-only and blocks memory writes", async () => {
  const DB = fakeD1();
  const prepare = DB.prepare.bind(DB);
  DB.prepare = sql => {
    if (sql.includes("FROM memory_consent")) throw new Error("synthetic D1 consent read failure");
    return prepare(sql);
  };
  let received;
  const chat = await worker.fetch(request("/v1/chat", {
    method: "POST", headers: authHeaders("user-a"),
    body: JSON.stringify({ message: "Devam", memory_permission: true, history: [
      { role: "user", content: "D1 hatasında kullanıcı geçmişi kalmalı." },
      { role: "assistant", content: "D1 hatasında asistan geçmişi düşmeli." }
    ] })
  }), apiEnv({ DB, AI: { run: async (_model, input) => {
    received = input.messages; return { response: "Sabit yanıt." };
  } } }));
  assert.equal(chat.status, 200);
  assert.ok(received.some(item => item.role === "user" && item.content.includes("D1 hatasında kullanıcı geçmişi kalmalı.")));
  assert.equal(received.some(item => item.content.includes("D1 hatasında asistan geçmişi düşmeli.")), false);
  const write = await worker.fetch(request("/v1/memories", {
    method: "POST", headers: authHeaders("user-a"),
    body: JSON.stringify({ id: "combined-d1-failure", content: "SYNTHETIC_MUST_NOT_WRITE" })
  }), apiEnv({ DB }));
  assert.equal(write.status, 503);
  await assertErrorContract(write, "MEMORY_CONSENT_UNAVAILABLE");
  assert.equal(DB.rows.some(row => row.id === "combined-d1-failure"), false);
});
