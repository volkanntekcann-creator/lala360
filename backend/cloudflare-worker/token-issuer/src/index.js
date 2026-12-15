const ALLOWED_SUBJECTS = new Set(["user-a", "user-b"]);
const DEFAULT_TTL_SECONDS = 900;
const MAX_TTL_SECONDS = 86400;
const MAX_BODY_BYTES = 2048;

function response(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "pragma": "no-cache",
      "x-content-type-options": "nosniff"
    }
  });
}

function decodeBase64Url(value) {
  const normalized = value.replace(/-/g, "+").replace(/_/g, "/");
  const padded = normalized + "=".repeat((4 - normalized.length % 4) % 4);
  return Uint8Array.from(atob(padded), character => character.charCodeAt(0));
}

function encodeBase64Url(value) {
  const bytes = typeof value === "string" ? new TextEncoder().encode(value) : value;
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}

async function signToken(claims, secret) {
  const header = encodeBase64Url(JSON.stringify({ alg: "HS256", typ: "JWT" }));
  const payload = encodeBase64Url(JSON.stringify(claims));
  const key = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const signature = await crypto.subtle.sign(
    "HMAC",
    key,
    new TextEncoder().encode(header + "." + payload)
  );
  return header + "." + payload + "." + encodeBase64Url(new Uint8Array(signature));
}

async function safeEqual(left, right) {
  const encoder = new TextEncoder();
  const a = await crypto.subtle.digest("SHA-256", encoder.encode(left));
  const b = await crypto.subtle.digest("SHA-256", encoder.encode(right));
  const leftBytes = new Uint8Array(a);
  const rightBytes = new Uint8Array(b);
  let difference = 0;
  for (let index = 0; index < leftBytes.length; index++) difference |= leftBytes[index] ^ rightBytes[index];
  return difference === 0;
}

export default {
  async fetch(request, env) {
    if (request.method !== "POST" || new URL(request.url).pathname !== "/issue") {
      return response({ error: "NOT_FOUND" }, 404);
    }

    // Rate limiting is mandatory and evaluated before checking the admin credential.
    const ip = request.headers.get("CF-Connecting-IP");
    if (!ip || !env.RATE_LIMITER || typeof env.RATE_LIMITER.limit !== "function") {
      return response({ error: "ISSUER_NOT_CONFIGURED" }, 503);
    }
    try {
      const rate = await env.RATE_LIMITER.limit({ key: ip });
      if (!rate.success) return response({ error: "RATE_LIMITED" }, 429);
    } catch {
      return response({ error: "ISSUER_NOT_CONFIGURED" }, 503);
    }

    const authorization = request.headers.get("Authorization") || "";
    const match = /^Bearer ([A-Za-z0-9._~-]+)$/.exec(authorization);
    if (!match || typeof env.ADMIN_TOKEN !== "string" || env.ADMIN_TOKEN.length < 32 ||
        !(await safeEqual(match[1], env.ADMIN_TOKEN))) {
      return response({ error: "ADMIN_UNAUTHORIZED" }, 401);
    }

    if (typeof env.LALA_SESSION_SECRET !== "string" || env.LALA_SESSION_SECRET.length < 32 ||
        typeof env.LALA_SESSION_ISSUER !== "string" || !env.LALA_SESSION_ISSUER ||
        typeof env.LALA_SESSION_AUDIENCE !== "string" || !env.LALA_SESSION_AUDIENCE) {
      return response({ error: "ISSUER_NOT_CONFIGURED" }, 503);
    }

    const declaredLength = Number(request.headers.get("content-length") || "0");
    if (Number.isFinite(declaredLength) && declaredLength > MAX_BODY_BYTES) {
      return response({ error: "BODY_TOO_LARGE" }, 413);
    }
    let raw = "";
    try {
      const reader = request.body?.getReader();
      if (!reader) return response({ error: "INVALID_JSON" }, 400);
      const decoder = new TextDecoder();
      let totalBytes = 0;
      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        totalBytes += value.byteLength;
        if (totalBytes > MAX_BODY_BYTES) {
          await reader.cancel();
          return response({ error: "BODY_TOO_LARGE" }, 413);
        }
        raw += decoder.decode(value, { stream: true });
      }
      raw += decoder.decode();
    } catch {
      return response({ error: "INVALID_JSON" }, 400);
    }
    let body;
    try {
      body = JSON.parse(raw);
    } catch {
      return response({ error: "INVALID_JSON" }, 400);
    }
    if (!body || typeof body !== "object" || Array.isArray(body)) {
      return response({ error: "INVALID_BODY" }, 400);
    }

    // Identity is selected only from this exact server-side allowlist.
    const sub = body.sub;
    if (typeof sub !== "string" || !ALLOWED_SUBJECTS.has(sub)) {
      return response({ error: "SUBJECT_FORBIDDEN" }, 403);
    }

    const ttlSeconds = body.ttlSeconds === undefined ? DEFAULT_TTL_SECONDS : body.ttlSeconds;
    if (!Number.isSafeInteger(ttlSeconds) || ttlSeconds <= 0 || ttlSeconds > MAX_TTL_SECONDS) {
      return response({ error: "INVALID_TTL" }, 400);
    }

    const iat = Math.floor(Date.now() / 1000);
    const exp = iat + ttlSeconds;
    const token = await signToken({
      sub,
      iat,
      exp,
      iss: env.LALA_SESSION_ISSUER,
      aud: env.LALA_SESSION_AUDIENCE
    }, env.LALA_SESSION_SECRET);

    return response({ token, token_type: "Bearer", expires_in: ttlSeconds, sub }, 200);
  }
};
