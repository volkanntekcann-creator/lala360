const encoder = new TextEncoder();
const decoder = new TextDecoder();
const GOOGLE_JWKS_URL = "https://www.googleapis.com/oauth2/v3/certs";
class GoogleKeyUnavailable extends Error {}
const ACCESS_TTL_SECONDS = 600;
const REFRESH_TTL_SECONDS = 30 * 24 * 60 * 60;
const CHALLENGE_TTL_SECONDS = 5 * 60;

const json = (value, status = 200, extraHeaders = {}) => new Response(JSON.stringify(value), {
  status,
  headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS", "Access-Control-Allow-Headers": "Content-Type, Authorization", "Access-Control-Max-Age": "86400", ...extraHeaders }
});
const base64url = (bytes) => btoa(String.fromCharCode(...new Uint8Array(bytes)))
  .replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
const decodeBase64url = (value) => {
  const normalized = value.replace(/-/g, "+").replace(/_/g, "/");
  const binary = atob(normalized + "=".repeat((4 - normalized.length % 4) % 4));
  return Uint8Array.from(binary, char => char.charCodeAt(0));
};
const encodeJson = (value) => base64url(encoder.encode(JSON.stringify(value)));
const decodeJson = (value) => JSON.parse(decoder.decode(decodeBase64url(value)));
const randomToken = (bytes = 32) => {
  const value = new Uint8Array(bytes);
  crypto.getRandomValues(value);
  return base64url(value);
};
const sha256 = async (value) => base64url(await crypto.subtle.digest("SHA-256", encoder.encode(value)));

let jwksCache = null;
let jwksExpiresAt = 0;

async function getGoogleJwks() {
  if (jwksCache && Date.now() < jwksExpiresAt) return jwksCache;
  let response;
  let data;
  try {
    response = await fetch(GOOGLE_JWKS_URL, { headers: { Accept: "application/json" } });
    if (!response.ok) throw new GoogleKeyUnavailable("Google signing keys unavailable");
    data = await response.json();
  } catch (error) {
    if (error instanceof GoogleKeyUnavailable) throw error;
    throw new GoogleKeyUnavailable("Google signing keys unavailable");
  }
  if (!Array.isArray(data.keys)) throw new GoogleKeyUnavailable("Invalid Google signing keys");
  jwksCache = data.keys;
  const cacheControl = response.headers.get("cache-control") || "";
  const maxAge = Number(cacheControl.match(/max-age=(\d+)/i)?.[1] || 3600);
  jwksExpiresAt = Date.now() + Math.min(Math.max(maxAge, 60), 3600) * 1000;
  return jwksCache;
}

export async function verifyGoogleIdToken(idToken, expectedClientId, expectedNonce, expectedAndroidClientId = "") {
  if (typeof idToken !== "string" || idToken.length > 12000) throw new Error("Invalid identity token");
  const parts = idToken.split(".");
  if (parts.length !== 3) throw new Error("Invalid identity token");
  const header = decodeJson(parts[0]);
  const claims = decodeJson(parts[1]);
  if (!header || header.alg !== "RS256" || typeof header.kid !== "string") throw new Error("Unsupported identity token");
  const keys = await getGoogleJwks();
  let jwk = keys.find(key => key.kid === header.kid && key.kty === "RSA" && key.use === "sig");
  if (!jwk) {
    jwksCache = null;
    jwksExpiresAt = 0;
    const refreshed = await getGoogleJwks();
    jwk = refreshed.find(key => key.kid === header.kid && key.kty === "RSA" && key.use === "sig");
  }
  if (!jwk) throw new Error("Unknown Google signing key");
  const key = await crypto.subtle.importKey(
    "jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]
  );
  const valid = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5", key, decodeBase64url(parts[2]), encoder.encode(parts[0] + "." + parts[1])
  );
  const now = Math.floor(Date.now() / 1000);
  const issuerValid = claims.iss === "https://accounts.google.com" || claims.iss === "accounts.google.com";
  // This Worker trusts only the configured Web client as the token audience.
  // Reject additional audiences rather than silently trusting an unconfigured client.
  const audienceValid = Array.isArray(claims.aud)
    ? claims.aud.length === 1 && claims.aud[0] === expectedClientId
    : claims.aud === expectedClientId;
  // Android Credential Manager uses the Web OAuth client as aud (server client)
  // and may identify the Android OAuth client as azp (authorized presenter).
  // Never accept an azp claim unless the Android client ID is explicitly configured.
  const authorizedPartyValid = claims.azp === undefined
    ? !Array.isArray(claims.aud) || claims.aud.length === 1
    : typeof expectedAndroidClientId === "string" &&
      expectedAndroidClientId.length > 0 &&
      claims.azp === expectedAndroidClientId;
  if (!valid || !issuerValid || !audienceValid || !authorizedPartyValid ||
      typeof claims.sub !== "string" || !claims.sub || claims.sub.length > 255 ||
      typeof claims.exp !== "number" || claims.exp <= now ||
      typeof claims.iat !== "number" || claims.iat > now + 60 ||
      claims.exp - claims.iat > 3600 ||
      (claims.nbf !== undefined && (typeof claims.nbf !== "number" || claims.nbf > now)) ||
      typeof claims.nonce !== "string" || claims.nonce !== expectedNonce) {
    throw new Error("Google identity token validation failed");
  }
  return { subject: claims.sub };
}

async function signAccessToken(userId, env) {
  const secret = env.LALA_SESSION_SECRET;
  if (typeof secret !== "string" || secret.length < 32 ||
      typeof env.LALA_SESSION_ISSUER !== "string" || !env.LALA_SESSION_ISSUER ||
      typeof env.LALA_SESSION_AUDIENCE !== "string" || !env.LALA_SESSION_AUDIENCE) {
    throw new Error("Session signing is not configured");
  }
  const now = Math.floor(Date.now() / 1000);
  const header = encodeJson({ alg: "HS256", typ: "JWT" });
  const payload = encodeJson({
    sub: userId, iss: env.LALA_SESSION_ISSUER, aud: env.LALA_SESSION_AUDIENCE,
    iat: now, exp: now + ACCESS_TTL_SECONDS
  });
  const input = header + "." + payload;
  const key = await crypto.subtle.importKey(
    "raw", encoder.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]
  );
  const signature = await crypto.subtle.sign("HMAC", key, encoder.encode(input));
  return { access_token: input + "." + base64url(signature), expires_in: ACCESS_TTL_SECONDS };
}

function configured(env) {
  return env.DB && typeof env.DB.prepare === "function" &&
    typeof env.GOOGLE_WEB_CLIENT_ID === "string" && env.GOOGLE_WEB_CLIENT_ID &&
    typeof env.LALA_SESSION_SECRET === "string" && env.LALA_SESSION_SECRET.length >= 32 &&
    typeof env.LALA_SESSION_ISSUER === "string" && env.LALA_SESSION_ISSUER &&
    typeof env.LALA_SESSION_AUDIENCE === "string" && env.LALA_SESSION_AUDIENCE;
}

async function readJson(request) {
  const length = Number(request.headers.get("content-length") || "0");
  if (Number.isFinite(length) && length > 16000) return null;
  try {
    const raw = await request.text();
    if (encoder.encode(raw).byteLength > 16000) return null;
    const body = JSON.parse(raw);
    return body && typeof body === "object" && !Array.isArray(body) ? body : null;
  } catch { return null; }
}

export async function handleAuthRequest(request, env, url) {
  if (!configured(env)) return json({ error: { code: "AUTH_NOT_CONFIGURED" } }, 503);
  const path = url.pathname;
  const method = request.method;
  const now = Math.floor(Date.now() / 1000);

  try {
    if (path === "/v1/auth/challenge" && method === "POST") {
      // Fail closed: challenge creation must never write D1 without its edge rate limit.
      if (!env.AUTH_CHALLENGE_LIMITER || typeof env.AUTH_CHALLENGE_LIMITER.limit !== "function") {
        return json({ error: { code: "AUTH_RATE_LIMITER_UNAVAILABLE" } }, 503);
      }
      const clientIp = request.headers.get("CF-Connecting-IP") || "unknown";
      const rateKey = "challenge:" + clientIp.slice(0, 64);
      const rate = await env.AUTH_CHALLENGE_LIMITER.limit({ key: rateKey });
      if (!rate || typeof rate.success !== "boolean") {
        return json({ error: { code: "AUTH_RATE_LIMITER_UNAVAILABLE" } }, 503);
      }
      if (!rate.success) {
        return json({ error: { code: "AUTH_RATE_LIMITED" } }, 429, { "retry-after": "60" });
      }

      // Expired challenges are short-lived credentials; delete at most 100 per
      // admitted request. The existing expiry index is reused; no schema change.
      try {
        await env.DB.prepare(
          "DELETE FROM auth_login_challenges WHERE challenge_id IN (SELECT challenge_id FROM auth_login_challenges WHERE expires_at <= ? ORDER BY expires_at ASC LIMIT 100)"
        ).bind(now).run();
      } catch (error) {
        console.warn("Lala360 expired challenge cleanup deferred:", String(error?.message || "D1 cleanup error").slice(0, 160));
      }

      const challengeId = randomToken(18);
      const nonce = randomToken(32);
      const expiresAt = now + CHALLENGE_TTL_SECONDS;
      await env.DB.prepare(
        "INSERT INTO auth_login_challenges (challenge_id, nonce, created_at, expires_at, consumed_at) VALUES (?, ?, ?, ?, NULL)"
      ).bind(challengeId, nonce, now, expiresAt).run();
      return json({ challenge_id: challengeId, nonce, expires_in: CHALLENGE_TTL_SECONDS });
    }

    if (path === "/v1/auth/google" && method === "POST") {
      const body = await readJson(request);
      if (!body || typeof body.challenge_id !== "string" || typeof body.id_token !== "string") {
        return json({ error: { code: "REQUEST_INVALID" } }, 400);
      }
      const challenge = await env.DB.prepare(
        "SELECT challenge_id, nonce, expires_at, consumed_at FROM auth_login_challenges WHERE challenge_id = ?"
      ).bind(body.challenge_id).first();
      if (!challenge || challenge.consumed_at !== null || challenge.expires_at <= now) {
        return json({ error: { code: "CHALLENGE_INVALID" } }, 401);
      }
      let identity;
      try {
        identity = await verifyGoogleIdToken(body.id_token, env.GOOGLE_WEB_CLIENT_ID, challenge.nonce, env.GOOGLE_ANDROID_CLIENT_ID);
      } catch (error) {
        if (error instanceof GoogleKeyUnavailable) return json({ error: { code: "GOOGLE_KEYS_UNAVAILABLE" } }, 503);
        return json({ error: { code: "GOOGLE_TOKEN_INVALID" } }, 401);
      }
      const consumed = await env.DB.prepare(
        "UPDATE auth_login_challenges SET consumed_at = ? WHERE challenge_id = ? AND consumed_at IS NULL AND expires_at > ?"
      ).bind(now, body.challenge_id, now).run();
      if (!consumed.meta || consumed.meta.changes !== 1) {
        return json({ error: { code: "CHALLENGE_REPLAYED" } }, 409);
      }
      const userId = "google:" + await sha256(identity.subject);
      return await createSession(env, userId, now);
    }

    if (path === "/v1/auth/refresh" && method === "POST") {
      const body = await readJson(request);
      if (!body || typeof body.refresh_token !== "string" || body.refresh_token.length < 32 || body.refresh_token.length > 256) {
        return json({ error: { code: "REQUEST_INVALID" } }, 400);
      }
      const tokenHash = await sha256(body.refresh_token);
      const row = await env.DB.prepare(
        "SELECT token_hash, family_id, user_id, expires_at, revoked_at, replaced_by_hash FROM auth_refresh_tokens WHERE token_hash = ?"
      ).bind(tokenHash).first();
      if (!row || row.expires_at <= now) return json({ error: { code: "REFRESH_INVALID" } }, 401);
      if (row.revoked_at !== null || row.replaced_by_hash !== null) {
        await env.DB.prepare(
          "UPDATE auth_refresh_tokens SET revoked_at = ? WHERE family_id = ? AND revoked_at IS NULL"
        ).bind(now, row.family_id).run();
        return json({ error: { code: "REFRESH_REUSE_DETECTED" } }, 401);
      }

      // Sign before mutating the current token so a configuration failure cannot strand the session.
      const access = await signAccessToken(row.user_id, env);
      const nextRefresh = randomToken(48);
      const nextHash = await sha256(nextRefresh);
      // D1 batch is transactional: the old token update and replacement insert either both commit or both roll back.
      const rotation = await env.DB.batch([
        env.DB.prepare(
          "UPDATE auth_refresh_tokens SET revoked_at = ?, replaced_by_hash = ? WHERE token_hash = ? AND revoked_at IS NULL AND replaced_by_hash IS NULL AND expires_at > ?"
        ).bind(now, nextHash, tokenHash, now),
        env.DB.prepare(
          "INSERT INTO auth_refresh_tokens (token_hash, family_id, user_id, created_at, expires_at, revoked_at, replaced_by_hash) SELECT ?, ?, ?, ?, ?, NULL, NULL WHERE EXISTS (SELECT 1 FROM auth_refresh_tokens WHERE token_hash = ? AND replaced_by_hash = ? AND revoked_at = ?)"
        ).bind(nextHash, row.family_id, row.user_id, now, now + REFRESH_TTL_SECONDS, tokenHash, nextHash, now)
      ]);
      const rotated = rotation?.[0];
      const inserted = rotation?.[1];
      if (!rotated?.meta || rotated.meta.changes !== 1) {
        await env.DB.prepare(
          "UPDATE auth_refresh_tokens SET revoked_at = ? WHERE family_id = ? AND revoked_at IS NULL"
        ).bind(now, row.family_id).run();
        return json({ error: { code: "REFRESH_REUSE_DETECTED" } }, 401);
      }
      if (!inserted?.meta || inserted.meta.changes !== 1) {
        throw new Error("Refresh token rotation did not create its replacement.");
      }
      return json({ ...access, refresh_token: nextRefresh, refresh_expires_in: REFRESH_TTL_SECONDS, user_id: row.user_id });
    }

    if (path === "/v1/auth/logout" && method === "POST") {
      const body = await readJson(request);
      if (!body || typeof body.refresh_token !== "string") return json({ error: { code: "REQUEST_INVALID" } }, 400);
      const tokenHash = await sha256(body.refresh_token);
      const row = await env.DB.prepare(
        "SELECT family_id FROM auth_refresh_tokens WHERE token_hash = ?"
      ).bind(tokenHash).first();
      if (row) {
        await env.DB.prepare(
          "UPDATE auth_refresh_tokens SET revoked_at = ? WHERE family_id = ? AND revoked_at IS NULL"
        ).bind(now, row.family_id).run();
      }
      return json({ ok: true });
    }
    return json({ error: { code: "NOT_FOUND" } }, 404);
  } catch {
    return json({ error: { code: "AUTH_SERVICE_UNAVAILABLE" } }, 503);
  }
}

async function createSession(env, userId, now) {
  const familyId = randomToken(18);
  const refreshToken = randomToken(48);
  const tokenHash = await sha256(refreshToken);
  const access = await signAccessToken(userId, env);
  await env.DB.prepare(
    "INSERT INTO auth_refresh_tokens (token_hash, family_id, user_id, created_at, expires_at, revoked_at, replaced_by_hash) VALUES (?, ?, ?, ?, ?, NULL, NULL)"
  ).bind(tokenHash, familyId, userId, now, now + REFRESH_TTL_SECONDS).run();
  return json({ ...access, refresh_token: refreshToken, refresh_expires_in: REFRESH_TTL_SECONDS, user_id: userId });
}
