import test from "node:test";
import assert from "node:assert/strict";
import { createHmac } from "node:crypto";
import worker from "../src/index.js";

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
const apiEnv = extra => ({ ...envBase, ...extra });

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
  const database = {
    rows,
    deletions,
    prepare(sql) {
      let values = [];
      return {
        bind(...args) { values = args; return this; },
        async all() {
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
          if (sql.startsWith("INSERT INTO memory_deletions")) {
            const [user_id, memory_id, deleted_at] = values;
            if (!deletions.some(item => item.user_id === user_id && item.memory_id === memory_id)) {
              deletions.push({ user_id, memory_id, deleted_at });
            }
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("INSERT OR IGNORE INTO memories")) {
            const [id, user_id, content, type, created_at, updated_at, deletionOwner, deletionId] = values;
            if (deletions.some(item => item.user_id === deletionOwner && item.memory_id === deletionId) ||
                rows.some(item => item.id === id && item.user_id === user_id)) {
              return { meta: { changes: 0 } };
            }
            rows.push({ id, user_id, content, type, created_at, updated_at });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("UPDATE")) {
            const [content, type, updated_at, id, owner, deletionOwner, deletionId] = values;
            const row = rows.find(item => item.id === id && item.user_id === owner);
            if (!row || deletions.some(item => item.user_id === deletionOwner && item.memory_id === deletionId)) {
              return { meta: { changes: 0 } };
            }
            Object.assign(row, { content, type, updated_at });
            return { meta: { changes: 1 } };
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
  assert.deepEqual(body.data, { reply: "Merhaba!" });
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
    LALA_ENVIRONMENT: "staging",
    LALA_TRACE_ALLOWED_SUBJECTS: JSON.stringify(["user-a"]),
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

test("chat trace is omitted unless explicitly requested", async () => {
  const response = await worker.fetch(request("/v1/chat", {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ message: "Merhaba" })
  }), apiEnv({ AI: { run: async () => ({ response: "Merhaba." }) } }));
  const body = await response.json();
  assert.equal(body.data.trace, undefined);
});

test("chat trace is returned only for explicitly allowlisted staging JWT subjects", async () => {
  const cases = [
    { name: "allowlisted staging subject", userId: "user-a", extra: { LALA_ENVIRONMENT: "staging", LALA_TRACE_ALLOWED_SUBJECTS: JSON.stringify(["user-a"]) }, expected: true },
    { name: "missing environment", userId: "user-a", extra: { LALA_TRACE_ALLOWED_SUBJECTS: JSON.stringify(["user-a"]) }, expected: false },
    { name: "production environment", userId: "user-a", extra: { LALA_ENVIRONMENT: "production", LALA_TRACE_ALLOWED_SUBJECTS: JSON.stringify(["user-a"]) }, expected: false },
    { name: "empty allowlist", userId: "user-a", extra: { LALA_ENVIRONMENT: "staging", LALA_TRACE_ALLOWED_SUBJECTS: "[]" }, expected: false },
    { name: "missing allowlist", userId: "user-a", extra: { LALA_ENVIRONMENT: "staging" }, expected: false },
    { name: "malformed allowlist", userId: "user-a", extra: { LALA_ENVIRONMENT: "staging", LALA_TRACE_ALLOWED_SUBJECTS: "not-json" }, expected: false },
    { name: "subject not allowlisted", userId: "user-b", extra: { LALA_ENVIRONMENT: "staging", LALA_TRACE_ALLOWED_SUBJECTS: JSON.stringify(["user-a"]) }, expected: false },
    { name: "client-supplied identity cannot grant trace access", userId: "user-a", extra: { LALA_ENVIRONMENT: "staging", LALA_TRACE_ALLOWED_SUBJECTS: JSON.stringify(["user-b"]) }, body: { user_id: "user-b" }, expected: false }
  ];

  for (const item of cases) {
    const response = await worker.fetch(request("/v1/chat", {
      method: "POST",
      headers: authHeaders(item.userId),
      body: JSON.stringify({ message: "Trace access check", include_trace: true, ...(item.body || {}) })
    }), apiEnv({
      ...item.extra,
      AI: { run: async () => ({ response: "Test reply." }) }
    }));
    assert.equal(response.status, 200, item.name);
    const body = await response.json();
    assert.equal(Object.hasOwn(body.data, "trace"), item.expected, item.name);
  }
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

test("D1 memory CRUD is scoped to the verified JWT subject", async () => {
  const DB = fakeD1();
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
  assert.deepEqual((await deletedResponse.json()).data, { deleted: true });
  assert.equal(DB.rows.length, 0);
  assert.equal(DB.deletions.length, 1);
  assert.equal(DB.deletions[0].user_id, "volkan-user");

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
  assert.equal(otherDelete.status, 200);
  assert.deepEqual((await otherDelete.json()).data, { deleted: true });

  assert.equal(DB.rows[0].content, "private note");
  assert.equal(DB.rows[0].user_id, "owner");
  assert.equal(DB.deletions.some(item => item.user_id === "other-user" && item.memory_id === created.id), true);
  assert.equal(DB.deletions.some(item => item.user_id === "owner" && item.memory_id === created.id), false);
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
});
