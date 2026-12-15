import test from "node:test";
import assert from "node:assert/strict";
import { createHmac } from "node:crypto";
import issuer from "../token-issuer/src/index.js";

const adminToken = "staging-admin-token-at-least-32-characters-long";
const signingSecret = "staging-hmac-secret-at-least-32-characters-long";
const envBase = {
  ADMIN_TOKEN: adminToken,
  LALA_SESSION_SECRET: signingSecret,
  LALA_SESSION_ISSUER: "lala360",
  LALA_SESSION_AUDIENCE: "lala360-api",
  RATE_LIMITER: { limit: async () => ({ success: true }) }
};
const makeRequest = (body, options = {}) => new Request("https://issuer.test/issue", {
  method: "POST",
  headers: {
    Authorization: "Bearer " + adminToken,
    "CF-Connecting-IP": "203.0.113.10",
    "Content-Type": "application/json",
    ...(options.headers || {})
  },
  body: typeof body === "string" ? body : JSON.stringify(body)
});
const decode = value => JSON.parse(Buffer.from(value, "base64url").toString("utf8"));

function verifyToken(token) {
  const [header, payload, signature] = token.split(".");
  const expected = createHmac("sha256", signingSecret)
    .update(header + "." + payload).digest("base64url");
  assert.equal(signature, expected);
  return { header: decode(header), claims: decode(payload) };
}

test("issues a valid user-a JWT with 900-second default TTL and verifier-matching claims", async () => {
  const response = await issuer.fetch(makeRequest({ sub: "user-a" }), envBase);
  assert.equal(response.status, 200);
  const body = await response.json();
  const { header, claims } = verifyToken(body.token);
  assert.deepEqual(header, { alg: "HS256", typ: "JWT" });
  assert.equal(claims.sub, "user-a");
  assert.equal(claims.iss, "lala360");
  assert.equal(claims.aud, "lala360-api");
  assert.equal(claims.exp - claims.iat, 900);
  assert.equal(body.expires_in, 900);
  assert.equal(body.token_type, "Bearer");
});

test("issues user-b token with a requested positive integer TTL", async () => {
  const response = await issuer.fetch(makeRequest({ sub: "user-b", ttlSeconds: 1200 }), envBase);
  assert.equal(response.status, 200);
  const { claims } = verifyToken((await response.json()).token);
  assert.equal(claims.sub, "user-b");
  assert.equal(claims.exp - claims.iat, 1200);
});

test("rejects empty, unknown, whitespace-padded, or query-only subjects", async () => {
  for (const body of [{ sub: "" }, { sub: "user-c" }, { sub: " user-a " }, {}]) {
    const response = await issuer.fetch(makeRequest(body), envBase);
    assert.equal(response.status, 403);
    assert.equal((await response.json()).error, "SUBJECT_FORBIDDEN");
  }
  const queryOnly = new Request("https://issuer.test/issue?sub=user-a", {
    method: "POST",
    headers: {
      Authorization: "Bearer " + adminToken,
      "CF-Connecting-IP": "203.0.113.10"
    },
    body: "{}"
  });
  assert.equal((await issuer.fetch(queryOnly, envBase)).status, 403);
});

test("rejects non-integer, non-positive, and over-24-hour TTL values", async () => {
  for (const ttlSeconds of [0, -1, 1.5, "900", 86401, Number.MAX_SAFE_INTEGER]) {
    const response = await issuer.fetch(makeRequest({ sub: "user-a", ttlSeconds }), envBase);
    assert.equal(response.status, 400);
    assert.equal((await response.json()).error, "INVALID_TTL");
  }
});

test("requires a valid admin bearer token", async () => {
  const response = await issuer.fetch(makeRequest({ sub: "user-a" }, {
    headers: { Authorization: "Bearer wrong-admin-token" }
  }), envBase);
  assert.equal(response.status, 401);
  assert.equal((await response.json()).error, "ADMIN_UNAUTHORIZED");
});

test("requires an IP and a working rate-limit binding before token issuance", async () => {
  const missingIp = new Request("https://issuer.test/issue", {
    method: "POST",
    headers: { Authorization: "Bearer " + adminToken },
    body: JSON.stringify({ sub: "user-a" })
  });
  assert.equal((await issuer.fetch(missingIp, envBase)).status, 503);
  const denied = await issuer.fetch(makeRequest({ sub: "user-a" }), {
    ...envBase,
    RATE_LIMITER: { limit: async () => ({ success: false }) }
  });
  assert.equal(denied.status, 429);
  assert.equal((await denied.json()).error, "RATE_LIMITED");
});

test("fails closed when rate limiter or signing configuration is unavailable", async () => {
  const noLimiter = await issuer.fetch(makeRequest({ sub: "user-a" }), {
    ...envBase, RATE_LIMITER: undefined
  });
  assert.equal(noLimiter.status, 503);
  const noSecret = await issuer.fetch(makeRequest({ sub: "user-a" }), {
    ...envBase, LALA_SESSION_SECRET: undefined
  });
  assert.equal(noSecret.status, 503);
});

test("rejects wrong methods and routes", async () => {
  const get = await issuer.fetch(new Request("https://issuer.test/issue"), envBase);
  assert.equal(get.status, 404);
  const wrongPath = await issuer.fetch(new Request("https://issuer.test/token", {
    method: "POST", headers: { "CF-Connecting-IP": "203.0.113.10" }, body: "{}"
  }), envBase);
  assert.equal(wrongPath.status, 404);
});

test("rejects oversized streamed bodies and malformed JSON", async () => {
  const oversized = await issuer.fetch(makeRequest({ sub: "user-a", extra: "x".repeat(3000) }), envBase);
  assert.equal(oversized.status, 413);
  assert.equal((await oversized.json()).error, "BODY_TOO_LARGE");
  const malformed = await issuer.fetch(makeRequest("{"), envBase);
  assert.equal(malformed.status, 400);
  assert.equal((await malformed.json()).error, "INVALID_JSON");
});
