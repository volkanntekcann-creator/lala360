import test from "node:test";
import assert from "node:assert/strict";
import worker from "../src/v1.js";

const secret = "test-session-secret-that-is-at-least-32-bytes";
const request = (ip = "203.0.113.10") => new Request("https://lala360.test/v1/auth/challenge", {
  method: "POST",
  headers: { "CF-Connecting-IP": ip, "Content-Type": "application/json" }
});

function fakeDb(initial = []) {
  const challenges = [...initial];
  const statements = [];
  return {
    challenges,
    statements,
    prepare(sql) {
      let values = [];
      return {
        bind(...args) { values = args; return this; },
        async run() {
          statements.push(sql);
          if (sql.startsWith("DELETE FROM auth_login_challenges")) {
            const [now] = values;
            const expired = challenges.filter(row => row.expires_at <= now)
              .sort((a, b) => a.expires_at - b.expires_at).slice(0, 100);
            const ids = new Set(expired.map(row => row.challenge_id));
            for (let i = challenges.length - 1; i >= 0; i--) {
              if (ids.has(challenges[i].challenge_id)) challenges.splice(i, 1);
            }
            return { meta: { changes: expired.length } };
          }
          if (sql.startsWith("INSERT INTO auth_login_challenges")) {
            const [challenge_id, nonce, created_at, expires_at, consumed_at] = values;
            challenges.push({ challenge_id, nonce, created_at, expires_at, consumed_at });
            return { meta: { changes: 1 } };
          }
          throw new Error("Unexpected SQL: " + sql);
        }
      };
    }
  };
}

function env(DB, limiter) {
  return {
    DB,
    GOOGLE_WEB_CLIENT_ID: "test-google-client-id",
    LALA_SESSION_SECRET: secret,
    LALA_SESSION_ISSUER: "lala360-test",
    LALA_SESSION_AUDIENCE: "lala360-api",
    AUTH_CHALLENGE_LIMITER: limiter
  };
}

test("challenge creation is rejected when the rate-limit binding is missing", async () => {
  const DB = fakeDb();
  const response = await worker.fetch(request(), env(DB, undefined));
  assert.equal(response.status, 503);
  assert.equal((await response.json()).error.code, "AUTH_RATE_LIMITER_UNAVAILABLE");
  assert.equal(DB.challenges.length, 0);
  assert.equal(DB.statements.length, 0);
});

test("challenge creation applies a per-IP rate limit before any D1 write", async () => {
  const DB = fakeDb();
  let received;
  const limiter = { async limit(input) { received = input; return { success: false }; } };
  const response = await worker.fetch(request("198.51.100.7"), env(DB, limiter));
  assert.equal(response.status, 429);
  assert.equal(response.headers.get("retry-after"), "60");
  assert.equal((await response.json()).error.code, "AUTH_RATE_LIMITED");
  assert.deepEqual(received, { key: "challenge:198.51.100.7" });
  assert.equal(DB.challenges.length, 0);
  assert.equal(DB.statements.length, 0);
});

test("challenge creation deletes at most 100 expired rows and then stores a fresh challenge", async () => {
  const now = Math.floor(Date.now() / 1000);
  const initial = Array.from({ length: 105 }, (_, i) => ({
    challenge_id: "expired-" + i, nonce: "old", created_at: now - 600,
    expires_at: now - 1, consumed_at: null
  }));
  initial.push({
    challenge_id: "still-valid", nonce: "valid", created_at: now,
    expires_at: now + 300, consumed_at: null
  });
  const DB = fakeDb(initial);
  let rateKey;
  const limiter = { async limit(input) { rateKey = input.key; return { success: true }; } };
  const response = await worker.fetch(request("192.0.2.15"), env(DB, limiter));
  assert.equal(response.status, 200);
  const body = await response.json();
  assert.equal(typeof body.challenge_id, "string");
  assert.equal(typeof body.nonce, "string");
  assert.equal(body.expires_in, 300);
  assert.equal(rateKey, "challenge:192.0.2.15");
  assert.equal(DB.challenges.filter(row => row.challenge_id.startsWith("expired-")).length, 5);
  assert.equal(DB.challenges.some(row => row.challenge_id === "still-valid"), true);
  assert.equal(DB.challenges.some(row => row.challenge_id === body.challenge_id), true);
  assert.match(DB.statements[0], /LIMIT 100/);
  assert.equal(DB.statements[1].startsWith("INSERT INTO auth_login_challenges"), true);
});

test("challenge creation remains available if bounded expiry cleanup fails", async () => {
  const DB = fakeDb();
  const originalPrepare = DB.prepare.bind(DB);
  DB.prepare = sql => {
    if (sql.startsWith("DELETE FROM auth_login_challenges")) {
      return { bind() { return this; }, async run() { throw new Error("cleanup unavailable"); } };
    }
    return originalPrepare(sql);
  };
  const response = await worker.fetch(request(), env(DB, { async limit() { return { success: true }; } }));
  assert.equal(response.status, 200);
  assert.equal(DB.challenges.length, 1);
});
