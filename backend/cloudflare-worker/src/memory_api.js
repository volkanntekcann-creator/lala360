const json = (value, status = 200) => new Response(JSON.stringify(value), {
  status,
  headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" }
});

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const MAX_CONTENT_LENGTH = 10000;
const MAX_TYPE_LENGTH = 64;
const MAX_BODY_BYTES = 48000;
const encoder = new TextEncoder();

const decodeBase64Url = (value) => {
  const normalized = value.replace(/-/g, "+").replace(/_/g, "/");
  const padded = normalized + "=".repeat((4 - normalized.length % 4) % 4);
  const binary = atob(padded);
  return Uint8Array.from(binary, char => char.charCodeAt(0));
};

const parseJsonPart = (value) => JSON.parse(new TextDecoder().decode(decodeBase64Url(value)));

async function authenticate(request, env) {
  const secret = env.LALA_SESSION_SECRET;
  const issuer = env.LALA_SESSION_ISSUER;
  const audience = env.LALA_SESSION_AUDIENCE;
  if (
    typeof secret !== "string" || secret.length < 32 ||
    typeof issuer !== "string" || !issuer ||
    typeof audience !== "string" || !audience
  ) {
    return { ok: false, status: 503, code: "AUTH_NOT_CONFIGURED", message: "Oturum doğrulama hizmeti yapılandırılmamış." };
  }

  const authorization = request.headers.get("Authorization") || "";
  const token = authorization.startsWith("Bearer ") ? authorization.slice(7).trim() : "";
  const parts = token.split(".");
  if (parts.length !== 3 || parts.some(part => !part)) {
    return { ok: false, status: 401, code: "AUTH_INVALID", message: "Oturum geçersiz veya süresi dolmuş." };
  }

  try {
    const header = parseJsonPart(parts[0]);
    const claims = parseJsonPart(parts[1]);
    if (!header || header.alg !== "HS256" || !claims || typeof claims !== "object") throw new Error("invalid token");

    const key = await crypto.subtle.importKey(
      "raw", encoder.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["verify"]
    );
    const valid = await crypto.subtle.verify(
      "HMAC", key, decodeBase64Url(parts[2]), encoder.encode(parts[0] + "." + parts[1])
    );
    if (!valid) throw new Error("invalid signature");

    const now = Math.floor(Date.now() / 1000);
    const audienceValid = Array.isArray(claims.aud)
      ? claims.aud.includes(audience)
      : claims.aud === audience;
    if (
      typeof claims.sub !== "string" || !claims.sub.trim() || claims.sub.length > 128 ||
      typeof claims.iat !== "number" || !Number.isFinite(claims.iat) || claims.iat > now + 60 ||
      typeof claims.exp !== "number" || !Number.isFinite(claims.exp) || claims.exp <= now ||
      claims.exp <= claims.iat || claims.exp - claims.iat > 86400 ||
      (claims.nbf !== undefined && (typeof claims.nbf !== "number" || !Number.isFinite(claims.nbf) || claims.nbf > now)) ||
      claims.iss !== issuer || !audience || !audienceValid
    ) throw new Error("invalid claims");

    return { ok: true, userId: claims.sub.trim() };
  } catch {
    return { ok: false, status: 401, code: "AUTH_INVALID", message: "Oturum geçersiz veya süresi dolmuş." };
  }
}

const responseError = (requestId, code, message, status) =>
  json({ error: { code, message, request_id: requestId } }, status);

const validText = (value, maxLength) =>
  typeof value === "string" && value.trim().length > 0 && Array.from(value).length <= maxLength;

async function readBody(request, requestId) {
  const declaredLength = Number(request.headers.get("content-length") || "0");
  if (Number.isFinite(declaredLength) && declaredLength > MAX_BODY_BYTES) {
    return { error: responseError(requestId, "REQUEST_TOO_LARGE", "İstek gövdesi çok büyük.", 413) };
  }
  let raw;
  try {
    raw = await request.text();
    if (encoder.encode(raw).byteLength > MAX_BODY_BYTES) {
      return { error: responseError(requestId, "REQUEST_TOO_LARGE", "İstek gövdesi çok büyük.", 413) };
    }
    const body = JSON.parse(raw);
    if (!body || typeof body !== "object" || Array.isArray(body)) throw new Error("invalid body");
    return { body };
  } catch {
    return { error: responseError(requestId, "REQUEST_INVALID", "İstek gövdesi geçersiz.", 400) };
  }
}

function validateMemory(body, requestId) {
  if (typeof body.id !== "string" || !UUID_PATTERN.test(body.id)) {
    return responseError(requestId, "MEMORY_ID_INVALID", "Hafıza kimliği geçerli UUID biçiminde olmalı.", 400);
  }
  if (!validText(body.content, MAX_CONTENT_LENGTH)) {
    return responseError(requestId, "MEMORY_CONTENT_INVALID", "Hafıza içeriği boş olamaz ve en fazla 10.000 karakter olabilir.", 400);
  }
  const type = body.type === undefined ? "manual" : body.type;
  if (!validText(type, MAX_TYPE_LENGTH)) {
    return responseError(requestId, "MEMORY_TYPE_INVALID", "Hafıza türü boş olamaz ve en fazla 64 karakter olabilir.", 400);
  }
  return { id: body.id.toLowerCase(), content: body.content, type };
}

export async function handleMemoryRequest(request, env, url) {
  const requestId = crypto.randomUUID();
  if (!env.DB || typeof env.DB.prepare !== "function") {
    return responseError(requestId, "MEMORY_STORAGE_UNAVAILABLE", "Hafıza servisi şu anda kullanılamıyor.", 503);
  }

  const auth = await authenticate(request, env);
  if (!auth.ok) return responseError(requestId, auth.code, auth.message, auth.status);
  const userId = auth.userId;
  const path = url.pathname;
  const method = request.method;

  try {
    if (path === "/v1/memories" && method === "GET") {
      const result = await env.DB.prepare(
        "SELECT m.id, m.content, m.type, m.created_at, m.updated_at FROM memories m WHERE m.user_id = ? AND NOT EXISTS (SELECT 1 FROM memory_deletions d WHERE d.user_id = m.user_id AND d.memory_id = m.id) ORDER BY m.created_at DESC"
      ).bind(userId).all();
      return json({ data: result.results || [], request_id: requestId });
    }

    if (path === "/v1/memories" && method === "POST") {
      const parsed = await readBody(request, requestId);
      if (parsed.error) return parsed.error;
      const memory = validateMemory(parsed.body, requestId);
      if (memory instanceof Response) return memory;
      const now = new Date().toISOString();
      await env.DB.prepare(
        "INSERT INTO memories (user_id, id, content, type, created_at, updated_at) SELECT ?, ?, ?, ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM memory_deletions WHERE user_id = ? AND memory_id = ?) ON CONFLICT(user_id, id) DO NOTHING"
      ).bind(userId, memory.id, memory.content, memory.type, now, now, userId, memory.id).run();

      const deleted = await env.DB.prepare(
        "SELECT memory_id FROM memory_deletions WHERE user_id = ? AND memory_id = ?"
      ).bind(userId, memory.id).first();
      if (deleted) {
        return responseError(requestId, "MEMORY_DELETED", "Bu hafıza daha önce silinmiş; eski kimliğiyle yeniden oluşturulamaz.", 409);
      }

      const existing = await env.DB.prepare(
        "SELECT id, content, type, created_at, updated_at FROM memories WHERE user_id = ? AND id = ?"
      ).bind(userId, memory.id).first();
      if (!existing) {
        return responseError(requestId, "MEMORY_STORAGE_UNAVAILABLE", "Hafıza kaydı doğrulanamadı.", 503);
      }
      if (existing.content !== memory.content || existing.type !== memory.type) {
        return responseError(requestId, "MEMORY_ID_CONFLICT", "Bu UUID farklı bir hafıza kaydı için zaten kullanılıyor.", 409);
      }
      return json({ data: existing, request_id: requestId }, 200);
    }

    const match = path.match(/^\/v1\/memories\/([^/]+)$/);
    if (match) {
      let id;
      try { id = decodeURIComponent(match[1]).toLowerCase(); }
      catch { return responseError(requestId, "MEMORY_ID_INVALID", "Hafıza kimliği geçersiz.", 400); }
      if (!UUID_PATTERN.test(id)) {
        return responseError(requestId, "MEMORY_ID_INVALID", "Hafıza kimliği geçerli UUID biçiminde olmalı.", 400);
      }

      if (method === "PUT") {
        const parsed = await readBody(request, requestId);
        if (parsed.error) return parsed.error;
        if (!validText(parsed.body.content, MAX_CONTENT_LENGTH)) {
          return responseError(requestId, "MEMORY_CONTENT_INVALID", "Hafıza içeriği boş olamaz ve en fazla 10.000 karakter olabilir.", 400);
        }
        const type = parsed.body.type === undefined ? "manual" : parsed.body.type;
        if (!validText(type, MAX_TYPE_LENGTH)) {
          return responseError(requestId, "MEMORY_TYPE_INVALID", "Hafıza türü boş olamaz ve en fazla 64 karakter olabilir.", 400);
        }
        const now = new Date().toISOString();
        const result = await env.DB.prepare(
          "UPDATE memories SET content = ?, type = ?, updated_at = ? WHERE user_id = ? AND id = ? AND NOT EXISTS (SELECT 1 FROM memory_deletions WHERE user_id = ? AND memory_id = ?)"
        ).bind(parsed.body.content, type, now, userId, id, userId, id).run();
        if (!result.meta || result.meta.changes === 0) {
          return responseError(requestId, "MEMORY_NOT_FOUND", "Hafıza kaydı bulunamadı.", 404);
        }
        const updated = await env.DB.prepare(
          "SELECT id, content, type, created_at, updated_at FROM memories WHERE user_id = ? AND id = ?"
        ).bind(userId, id).first();
        return json({ data: updated, request_id: requestId });
      }

      if (method === "DELETE") {
        await env.DB.batch([
          env.DB.prepare(
            "INSERT INTO memory_deletions (user_id, memory_id, deleted_at) VALUES (?, ?, ?) ON CONFLICT(user_id, memory_id) DO NOTHING"
          ).bind(userId, id, new Date().toISOString()),
          env.DB.prepare(
            "DELETE FROM memories WHERE user_id = ? AND id = ?"
          ).bind(userId, id)
        ]);
        return json({ data: { id, deleted: true }, request_id: requestId });
      }
    }

    return responseError(requestId, "NOT_FOUND", "İstenen hafıza kaydı bulunamadı.", 404);
  } catch {
    return responseError(requestId, "MEMORY_STORAGE_UNAVAILABLE", "Hafıza servisi şu anda kullanılamıyor.", 503);
  }
}
