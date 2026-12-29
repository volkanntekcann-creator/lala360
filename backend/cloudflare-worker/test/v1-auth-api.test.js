import test from "node:test";
import assert from "node:assert/strict";
import { webcrypto } from "node:crypto";
import worker from "../src/v1.js";

if (!globalThis.crypto) globalThis.crypto = webcrypto;

const encoder = new TextEncoder();
const b64url = (bytes) => Buffer.from(bytes).toString("base64url");
const encode = (value) => Buffer.from(JSON.stringify(value)).toString("base64url");
const clientId = "lala360-test-web-client.apps.googleusercontent.com";
const androidClientId = "lala360-test-android-client.apps.googleusercontent.com";
const sessionSecret = "local-ci-session-secret-at-least-32-bytes";
const env = {
  GOOGLE_WEB_CLIENT_ID: clientId,
  GOOGLE_ANDROID_CLIENT_ID: androidClientId,
  LALA_SESSION_SECRET: sessionSecret,
  LALA_SESSION_ISSUER: "lala360",
  LALA_SESSION_AUDIENCE: "lala360-api",
  AUTH_CHALLENGE_LIMITER: { async limit() { return { success: true }; } }
};

const { privateKey, publicKey } = await crypto.subtle.generateKey(
  { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
  true, ["sign", "verify"]
);
const publicJwk = await crypto.subtle.exportKey("jwk", publicKey);
publicJwk.kid = "test-google-key";
publicJwk.use = "sig";
publicJwk.alg = "RS256";
const originalFetch = globalThis.fetch;
globalThis.fetch = async () => new Response(JSON.stringify({ keys: [publicJwk] }), {
  status: 200, headers: { "content-type": "application/json", "cache-control": "public, max-age=3600" }
});

async function googleToken(nonce, overrides = {}) {
  const now = Math.floor(Date.now() / 1000);
  const header = encode({ alg: "RS256", typ: "JWT", kid: "test-google-key" });
  const claims = {
    iss: "https://accounts.google.com", aud: clientId, sub: "google-user-123",
    iat: now, exp: now + 300, nonce, ...overrides
  };
  const payload = encode(claims);
  const input = header + "." + payload;
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", privateKey, encoder.encode(input));
  return input + "." + b64url(signature);
}

class FakeD1 {
  constructor() {
    this.challenges = new Map();
    this.tokens = new Map();
    this.failNextRefreshInsert = false;
  }
  async batch(statements) {
    const snapshot = new Map([...this.tokens].map(([key, value]) => [key, { ...value }]));
    try {
      const results = [];
      for (const statement of statements) results.push(await statement.run());
      return results;
    } catch (error) {
      this.tokens = snapshot;
      throw error;
    }
  }
  prepare(sql) {
    const db = this;
    let args = [];
    return {
      bind(...values) { args = values; return this; },
      async run() {
        if (sql.startsWith("DELETE FROM auth_login_challenges")) {
          const [now] = args;
          let changes = 0;
          for (const [id, row] of db.challenges) {
            if (row.expires_at <= now) { db.challenges.delete(id); changes += 1; }
          }
          return { meta: { changes } };
        }
        if (sql.startsWith("INSERT INTO auth_login_challenges")) {
          const [id, nonce, created, expires] = args;
          db.challenges.set(id, { challenge_id: id, nonce, created_at: created, expires_at: expires, consumed_at: null });
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("UPDATE auth_login_challenges")) {
          const [consumed, id, now] = args;
          const row = db.challenges.get(id);
          if (!row || row.consumed_at !== null || row.expires_at <= now) return { meta: { changes: 0 } };
          row.consumed_at = consumed;
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("INSERT INTO auth_refresh_tokens") && sql.includes("SELECT ?")) {
          const [hash, family, user, created, expires, oldHash, replacementHash, revokedAt] = args;
          const old = db.tokens.get(oldHash);
          if (!old || old.replaced_by_hash !== replacementHash || old.revoked_at !== revokedAt) return { meta: { changes: 0 } };
          if (db.failNextRefreshInsert) { db.failNextRefreshInsert = false; throw new Error("simulated replacement insert failure"); }
          if (db.tokens.has(hash)) throw new Error("duplicate token");
          db.tokens.set(hash, { token_hash: hash, family_id: family, user_id: user, created_at: created, expires_at: expires, revoked_at: null, replaced_by_hash: null });
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("INSERT INTO auth_refresh_tokens")) {
          const [hash, family, user, created, expires] = args;
          if (db.failNextRefreshInsert) { db.failNextRefreshInsert = false; throw new Error("simulated refresh insert failure"); }
          if (db.tokens.has(hash)) throw new Error("duplicate token");
          db.tokens.set(hash, { token_hash: hash, family_id: family, user_id: user, created_at: created, expires_at: expires, revoked_at: null, replaced_by_hash: null });
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("UPDATE auth_refresh_tokens SET revoked_at = ?, replaced_by_hash = ?")) {
          const [revoked, nextHash, hash, now] = args;
          const row = db.tokens.get(hash);
          if (!row || row.revoked_at !== null || row.replaced_by_hash !== null || row.expires_at <= now) return { meta: { changes: 0 } };
          row.revoked_at = revoked;
          row.replaced_by_hash = nextHash;
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("UPDATE auth_refresh_tokens SET revoked_at = ? WHERE family_id = ?")) {
          const [revoked, family] = args;
          let changes = 0;
          for (const row of db.tokens.values()) {
            if (row.family_id === family && row.revoked_at === null) { row.revoked_at = revoked; changes += 1; }
          }
          return { meta: { changes } };
        }
        throw new Error("Unexpected run SQL: " + sql);
      },
      async first() {
        if (sql.includes("FROM auth_login_challenges WHERE challenge_id = ?")) {
          return db.challenges.get(args[0]) || null;
        }
        if (sql.includes("FROM auth_refresh_tokens WHERE token_hash = ?")) {
          const row = db.tokens.get(args[0]);
          if (!row) return null;
          if (sql.includes("SELECT family_id FROM")) return { family_id: row.family_id };
          return { ...row };
        }
        throw new Error("Unexpected first SQL: " + sql);
      }
    };
  }
}

async function post(db, path, body) {
  return worker.fetch(new Request("https://lala360.test" + path, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body)
  }), { ...env, DB: db });
}

async function signIn(db, tokenOverrides = {}) {
  const challengeResponse = await post(db, "/v1/auth/challenge", {});
  assert.equal(challengeResponse.status, 200);
  const challenge = await challengeResponse.json();
  const idToken = await googleToken(challenge.nonce, tokenOverrides);
  const loginResponse = await post(db, "/v1/auth/google", {
    challenge_id: challenge.challenge_id, id_token: idToken
  });
  return { challenge, loginResponse };
}

test("Google challenge sign-in returns Lala360 access and refresh tokens", async () => {
  const db = new FakeD1();
  const { loginResponse } = await signIn(db);
  assert.equal(loginResponse.status, 200);
  const session = await loginResponse.json();
  assert.equal(session.expires_in, 600);
  assert.equal(session.refresh_expires_in, 30 * 24 * 60 * 60);
  assert.match(session.user_id, /^google:[A-Za-z0-9_-]{43}$/);
  assert.equal(session.access_token.split(".").length, 3);
  assert.equal(db.tokens.size, 1);
  assert.notEqual([...db.tokens.keys()][0], session.refresh_token);
});

test("Google login challenge is single-use", async () => {
  const db = new FakeD1();
  const { challenge, loginResponse } = await signIn(db);
  assert.equal(loginResponse.status, 200);
  const replay = await post(db, "/v1/auth/google", {
    challenge_id: challenge.challenge_id,
    id_token: await googleToken(challenge.nonce)
  });
  assert.equal(replay.status, 401);
  assert.equal((await replay.json()).error.code, "CHALLENGE_INVALID");
});

test("Google Android ID token accepts Web audience with configured Android authorized party", async () => {
  const db = new FakeD1();
  const { loginResponse } = await signIn(db, { azp: androidClientId });
  assert.equal(loginResponse.status, 200);
  assert.equal(db.tokens.size, 1);
});

test("Google Android ID token rejects an unconfigured or mismatched authorized party", async () => {
  const db = new FakeD1();
  const challenge = await (await post(db, "/v1/auth/challenge", {})).json();
  const wrongParty = await post(db, "/v1/auth/google", {
    challenge_id: challenge.challenge_id,
    id_token: await googleToken(challenge.nonce, { azp: "another-android-client.apps.googleusercontent.com" })
  });
  assert.equal(wrongParty.status, 401);

  const challenge2 = await (await post(db, "/v1/auth/challenge", {})).json();
  const tokenWithoutAndroidConfig = await googleToken(challenge2.nonce, { azp: androidClientId });
  const response = await worker.fetch(new Request("https://lala360.test/v1/auth/google", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ challenge_id: challenge2.challenge_id, id_token: tokenWithoutAndroidConfig })
  }), { ...env, GOOGLE_ANDROID_CLIENT_ID: undefined, DB: db });
  assert.equal(response.status, 401);
  assert.equal(db.tokens.size, 0);
});



test("Google ID token accepts a single-value audience array with configured Android authorized party", async () => {
  const db = new FakeD1();
  const { loginResponse } = await signIn(db, {
    aud: [clientId],
    azp: androidClientId
  });
  assert.equal(loginResponse.status, 200);
  assert.equal(db.tokens.size, 1);
});

test("Google ID token rejects untrusted additional audiences even with matching Android authorized party", async () => {
  const db = new FakeD1();
  const challenge = await (await post(db, "/v1/auth/challenge", {})).json();
  const response = await post(db, "/v1/auth/google", {
    challenge_id: challenge.challenge_id,
    id_token: await googleToken(challenge.nonce, {
      aud: [clientId, "another-registered-audience.apps.googleusercontent.com"],
      azp: androidClientId
    })
  });
  assert.equal(response.status, 401);
  assert.equal(db.tokens.size, 0);
});

test("Google ID token rejects multiple audiences when authorized party is absent", async () => {
  const db = new FakeD1();
  const challenge = await (await post(db, "/v1/auth/challenge", {})).json();
  const response = await post(db, "/v1/auth/google", {
    challenge_id: challenge.challenge_id,
    id_token: await googleToken(challenge.nonce, {
      aud: [clientId, "another-registered-audience.apps.googleusercontent.com"]
    })
  });
  assert.equal(response.status, 401);
  assert.equal(db.tokens.size, 0);
});

test("Google ID token rejects audience arrays that do not include the Web client ID", async () => {
  const db = new FakeD1();
  const challenge = await (await post(db, "/v1/auth/challenge", {})).json();
  const response = await post(db, "/v1/auth/google", {
    challenge_id: challenge.challenge_id,
    id_token: await googleToken(challenge.nonce, {
      aud: ["another-registered-audience.apps.googleusercontent.com"],
      azp: androidClientId
    })
  });
  assert.equal(response.status, 401);
  assert.equal(db.tokens.size, 0);
});

test("Google ID token rejects wrong audience and wrong nonce", async () => {
  const db = new FakeD1();
  const challenge = await (await post(db, "/v1/auth/challenge", {})).json();
  const wrongAudience = await post(db, "/v1/auth/google", {
    challenge_id: challenge.challenge_id,
    id_token: await googleToken(challenge.nonce, { aud: "another-client.apps.googleusercontent.com" })
  });
  assert.equal(wrongAudience.status, 401);
  const challenge2 = await (await post(db, "/v1/auth/challenge", {})).json();
  const wrongNonce = await post(db, "/v1/auth/google", {
    challenge_id: challenge2.challenge_id,
    id_token: await googleToken("not-the-server-nonce")
  });
  assert.equal(wrongNonce.status, 401);
});

test("refresh rotates token and stores only SHA-256 token hashes", async () => {
  const db = new FakeD1();
  const { loginResponse } = await signIn(db);
  const session = await loginResponse.json();
  const response = await post(db, "/v1/auth/refresh", { refresh_token: session.refresh_token });
  assert.equal(response.status, 200);
  const rotated = await response.json();
  assert.notEqual(rotated.refresh_token, session.refresh_token);
  assert.equal(db.tokens.size, 2);
  assert.ok([...db.tokens.keys()].every(hash => hash !== session.refresh_token));
  const old = [...db.tokens.values()].find(row => row.replaced_by_hash !== null);
  assert.ok(old.revoked_at !== null);
});

test("refresh rotation rolls back the old-token revocation if replacement insertion fails", async () => {
  const db = new FakeD1();
  const session = await (await (await signIn(db)).loginResponse).json();
  db.failNextRefreshInsert = true;
  const response = await post(db, "/v1/auth/refresh", { refresh_token: session.refresh_token });
  assert.equal(response.status, 503);
  assert.equal(db.tokens.size, 1);
  const onlyToken = [...db.tokens.values()][0];
  assert.equal(onlyToken.revoked_at, null);
  assert.equal(onlyToken.replaced_by_hash, null);
});
test("reuse of a rotated refresh token revokes the complete token family", async () => {
  const db = new FakeD1();
  const session = await (await (await signIn(db)).loginResponse).json();
  const rotated = await (await post(db, "/v1/auth/refresh", { refresh_token: session.refresh_token })).json();
  const replay = await post(db, "/v1/auth/refresh", { refresh_token: session.refresh_token });
  assert.equal(replay.status, 401);
  assert.equal((await replay.json()).error.code, "REFRESH_REUSE_DETECTED");
  assert.ok([...db.tokens.values()].filter(row => row.family_id === [...db.tokens.values()][0].family_id)
    .every(row => row.revoked_at !== null));
  const afterRevocation = await post(db, "/v1/auth/refresh", { refresh_token: rotated.refresh_token });
  assert.equal(afterRevocation.status, 401);
});

test("logout revokes all refresh tokens in the session family", async () => {
  const db = new FakeD1();
  const session = await (await (await signIn(db)).loginResponse).json();
  const rotated = await (await post(db, "/v1/auth/refresh", { refresh_token: session.refresh_token })).json();
  const logout = await post(db, "/v1/auth/logout", { refresh_token: rotated.refresh_token });
  assert.equal(logout.status, 200);
  assert.ok([...db.tokens.values()].every(row => row.revoked_at !== null));
});

test("auth routes fail closed when secrets or Google client ID are missing", async () => {
  const response = await worker.fetch(new Request("https://lala360.test/v1/auth/challenge", { method: "POST" }), {
    DB: new FakeD1(), LALA_SESSION_SECRET: "short"
  });
  assert.equal(response.status, 503);
  assert.equal((await response.json()).error.code, "AUTH_NOT_CONFIGURED");
});

test("auth routes reject malformed request bodies", async () => {
  const response = await post(new FakeD1(), "/v1/auth/google", { id_token: "not-a-jwt" });
  assert.equal(response.status, 400);
});

test.after(() => { globalThis.fetch = originalFetch; });


test("Google auth responses and preflight include CORS headers", async () => {
  const db = new FakeD1();
  const response = await post(db, "/v1/auth/challenge", {});
  assert.equal(response.status, 200);
  assert.equal(response.headers.get("Access-Control-Allow-Origin"), "*");
  assert.match(response.headers.get("Access-Control-Allow-Headers") || "", /Authorization/);

  const preflight = await worker.fetch(new Request("https://lala360.test/v1/auth/google", {
    method: "OPTIONS",
    headers: { Origin: "https://client.example", "Access-Control-Request-Method": "POST" }
  }), { ...env, DB: db });
  assert.equal(preflight.status, 204);
  assert.equal(preflight.headers.get("Access-Control-Allow-Origin"), "*");
});
