const EMBEDDING_MODEL = "@cf/baai/bge-m3";
const EMBEDDING_DIMENSIONS = 1024;
const MAX_INDEXED_MEMORIES = 500;
const EMBEDDING_BATCH_SIZE = 16;
const DEFAULT_TOP_K = 8;

function parseMemory(content) {
  try {
    const parsed = JSON.parse(content);
    if (parsed && typeof parsed === "object") {
      const title = typeof parsed.title === "string" ? parsed.title.trim() : "";
      const detail = typeof parsed.detail === "string" ? parsed.detail.trim() : "";
      if (title || detail) return { title: title || "Not", detail: detail || content };
    }
  } catch {
    // Older/plain-text memory rows remain searchable as content.
  }
  return { title: "Not", detail: String(content || "").trim() };
}

function embeddingVectors(output, expectedCount) {
  const data = output?.data ?? output?.result?.data;
  if (!Array.isArray(data)) throw new Error("Embedding response has no data array");
  const vectors = data.length > 0 && Array.isArray(data[0]) ? data : [data];
  if (vectors.length !== expectedCount) {
    throw new Error("Embedding response count does not match input count");
  }
  return vectors.map(vector => {
    if (!Array.isArray(vector) || vector.length !== EMBEDDING_DIMENSIONS ||
        !vector.every(value => typeof value === "number" && Number.isFinite(value))) {
      throw new Error("Embedding vector has an unexpected shape or dimension");
    }
    return vector;
  });
}

async function hashText(value) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(digest), byte => byte.toString(16).padStart(2, "0")).join("");
}

async function hashUserId(userId, secret) {
  const key = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const digest = await crypto.subtle.sign(
    "HMAC",
    key,
    new TextEncoder().encode("lala360:vector-tenant:v1:" + userId)
  );
  return Array.from(new Uint8Array(digest), byte => byte.toString(16).padStart(2, "0")).join("");
}

async function embedBatch(ai, texts) {
  const output = await ai.run(EMBEDDING_MODEL, { text: texts });
  return embeddingVectors(output, texts.length);
}

async function vectorIdForMemory(memoryId, tenantKey) {
  return hashText("lala360:memory-vector:v1:" + tenantKey + ":" + memoryId);
}

async function requeueTombstonedVectorCleanup(env, userId, memoryId, vectorId) {
  const now = new Date().toISOString();
  await env.DB.prepare(
    "INSERT INTO memory_vector_cleanup (user_id, memory_id, vector_id, status, attempts, next_attempt_at, lease_until, lease_token, last_error_code, created_at, completed_at) " +
    "SELECT ?, d.memory_id, ?, 'pending', 0, ?, NULL, NULL, NULL, ?, NULL FROM memory_deletions d WHERE d.user_id = ? AND d.memory_id = ? " +
    "ON CONFLICT(user_id, memory_id) DO UPDATE SET vector_id = excluded.vector_id, status = 'pending', attempts = 0, next_attempt_at = excluded.next_attempt_at, lease_until = NULL, lease_token = NULL, last_error_code = NULL, completed_at = NULL"
  ).bind(userId, vectorId, now, now, userId, memoryId).run();
}

export async function vectorIdForUserMemory(memoryId, userId, secret) {
  if (!memoryId || typeof userId !== "string" || typeof secret !== "string" || secret.length < 32) {
    throw new Error("Memory vector identity is not configured");
  }
  const tenantKey = await hashUserId(userId, secret);
  return vectorIdForMemory(memoryId, tenantKey);
}

async function syncUserMemories(env, userId, tenantKey) {
  const rowsResult = await env.DB.prepare(
    "SELECT m.id, m.content, m.updated_at FROM memories m WHERE m.user_id = ? AND NOT EXISTS (SELECT 1 FROM memory_deletions d WHERE d.user_id = m.user_id AND d.memory_id = m.id) ORDER BY m.updated_at DESC LIMIT ?"
  ).bind(userId, MAX_INDEXED_MEMORIES + 1).all();
  const fetchedRows = rowsResult.results || [];
  const corpusTruncated = fetchedRows.length > MAX_INDEXED_MEMORIES;
  const rows = fetchedRows.slice(0, MAX_INDEXED_MEMORIES);
  if (!rows.length) return { indexedCount: 0, corpusCount: 0, corpusTruncated, freshVectors: [] };

  const syncResult = await env.DB.prepare(
    "SELECT memory_id, content_hash, embedding_model, tenant_key FROM memory_vector_sync WHERE user_id = ?"
  ).bind(userId).all();
  const syncById = new Map((syncResult.results || []).map(row => [row.memory_id, row]));
  const pending = [];
  for (const row of rows) {
    const contentHash = await hashText(row.content);
    const previous = syncById.get(row.id);
    if (!previous || previous.content_hash !== contentHash ||
        previous.embedding_model !== EMBEDDING_MODEL || previous.tenant_key !== tenantKey) {
      pending.push({ ...row, contentHash });
    }
  }

  let indexedCount = 0;
  const freshVectors = [];
  for (let offset = 0; offset < pending.length; offset += EMBEDDING_BATCH_SIZE) {
    const batch = pending.slice(offset, offset + EMBEDDING_BATCH_SIZE);
    const texts = batch.map(row => {
      const memory = parseMemory(row.content);
      return memory.title + "\n" + memory.detail;
    });
    const vectors = await embedBatch(env.AI, texts);
    for (const row of batch) {
      const previous = syncById.get(row.id);
      if (previous?.tenant_key && previous.tenant_key !== tenantKey) {
        await env.MEMORY_INDEX.deleteByIds([await vectorIdForMemory(row.id, previous.tenant_key)]);
      }
    }
    const vectorRecords = await Promise.all(batch.map(async (row, index) => ({
      id: await vectorIdForMemory(row.id, tenantKey),
      values: vectors[index],
      metadata: { user_key: tenantKey, memory_id: row.id }
    })));
    await env.MEMORY_INDEX.upsert(vectorRecords);

    // Vectorize writes can finish after a concurrent DELETE has committed its
    // tombstone and even after the cleanup worker has removed the old vector.
    // Re-read D1 after the external write; only acknowledge rows whose current
    // content still matches the embedded snapshot and which remain untombstoned.
    const placeholders = batch.map(() => "?").join(", ");
    const currentResult = await env.DB.prepare(
      "SELECT m.id, m.content FROM memories m WHERE m.user_id = ? AND m.id IN (" + placeholders + ") AND NOT EXISTS (SELECT 1 FROM memory_deletions d WHERE d.user_id = m.user_id AND d.memory_id = m.id)"
    ).bind(userId, ...batch.map(row => row.id)).all();
    const currentById = new Map((currentResult.results || []).map(row => [row.id, row]));
    const stillCurrent = batch.filter(row => {
      const current = currentById.get(row.id);
      return current && current.content === row.content;
    });
    const stale = batch.filter(row => !stillCurrent.some(current => current.id === row.id));
    if (stale.length) {
      const staleVectorIds = await Promise.all(stale.map(row => vectorIdForMemory(row.id, tenantKey)));
      try {
        await env.MEMORY_INDEX.deleteByIds(staleVectorIds);
      } catch (error) {
        // A DELETE may have completed its first cleanup before this late upsert.
        // Re-open the tombstone-backed job so the scheduled worker retries the late vector deletion.
        for (let index = 0; index < stale.length; index++) {
          await requeueTombstonedVectorCleanup(env, userId, stale[index].id, staleVectorIds[index]);
        }
        throw error;
      }
    }
    for (const row of stillCurrent) {
      const vector = vectors[batch.findIndex(item => item.id === row.id)];
      freshVectors.push({ memoryId: row.id, vector });
      await env.DB.prepare(
        "INSERT INTO memory_vector_sync (user_id, memory_id, content_hash, embedding_model, tenant_key, updated_at) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT(user_id, memory_id) DO UPDATE SET content_hash = excluded.content_hash, embedding_model = excluded.embedding_model, tenant_key = excluded.tenant_key, updated_at = excluded.updated_at"
      ).bind(userId, row.id, await hashText(row.content), EMBEDDING_MODEL, tenantKey, new Date().toISOString()).run();
    }
    indexedCount += stillCurrent.length;
  }
  return {
    indexedCount,
    corpusCount: rows.length,
    corpusTruncated,
    freshVectors
  };
}

export async function deleteMemoryVector(index, memoryId, userId, secret) {
  if (!index || typeof index.deleteByIds !== "function" || !memoryId ||
      typeof userId !== "string" || typeof secret !== "string") return false;
  const tenantKey = await hashUserId(userId, secret);
  await index.deleteByIds([await vectorIdForMemory(memoryId, tenantKey)]);
  return true;
}

function cosineSimilarity(left, right) {
  let dot = 0;
  let leftNorm = 0;
  let rightNorm = 0;
  for (let index = 0; index < left.length; index++) {
    dot += left[index] * right[index];
    leftNorm += left[index] * left[index];
    rightNorm += right[index] * right[index];
  }
  if (!leftNorm || !rightNorm) return 0;
  return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
}

export async function retrieveRelevantMemories(env, userId, query, options = {}) {
  const startedAt = Date.now();
  if (!env?.AI || typeof env.AI.run !== "function" ||
      !env?.MEMORY_INDEX || typeof env.MEMORY_INDEX.query !== "function" ||
      typeof env.MEMORY_INDEX.upsert !== "function" ||
      typeof env.MEMORY_INDEX.describe !== "function" ||
      !env?.DB || typeof env.DB.prepare !== "function" ||
      typeof env.LALA_SESSION_SECRET !== "string" || env.LALA_SESSION_SECRET.length < 32) {
    return {
      status: "not_configured",
      memories: [],
      trace: {
        retrieval_observed: false,
        retrieval_strategy: "none",
        retrieved_memory_ids: [],
        retrieval_model: EMBEDDING_MODEL,
        retrieval_ms: Date.now() - startedAt
      }
    };
  }

  try {
    const indexDescription = await env.MEMORY_INDEX.describe();
    if (indexDescription?.dimensions !== EMBEDDING_DIMENSIONS || indexDescription?.metric !== "cosine") {
      throw new Error("Vectorize index must be configured for 1024 dimensions with cosine distance");
    }
    const tenantKey = await hashUserId(userId, env.LALA_SESSION_SECRET);
    const sync = await syncUserMemories(env, userId, tenantKey);
    const [queryVector] = await embedBatch(env.AI, [query]);
    const topK = Math.min(Math.max(Number(options.topK) || DEFAULT_TOP_K, 1), 20);
    const vectorResult = await env.MEMORY_INDEX.query(queryVector, {
      topK,
      filter: { user_key: tenantKey },
      returnMetadata: "all"
    });
    const matchByMemoryId = new Map();
    for (const match of (Array.isArray(vectorResult?.matches) ? vectorResult.matches : [])) {
      const memoryId = match?.metadata?.memory_id;
      if (typeof memoryId === "string" && memoryId.length <= 128) {
        matchByMemoryId.set(memoryId, match);
      }
    }
    // Vectorize writes are eventually visible. Rank freshly embedded D1 rows
    // locally so a memory saved moments ago can still be used in this request.
    for (const fresh of sync.freshVectors) {
      matchByMemoryId.set(fresh.memoryId, {
        score: cosineSimilarity(queryVector, fresh.vector),
        metadata: { memory_id: fresh.memoryId }
      });
    }
    const matches = [...matchByMemoryId.values()]
      .sort((left, right) => (right.score ?? -1) - (left.score ?? -1))
      .slice(0, topK);
    const ids = [...new Set(matches
      .filter(match => typeof match?.metadata?.memory_id === "string" &&
        match.metadata.memory_id.length <= 128)
      .map(match => match.metadata.memory_id))];

    let ownedRows = [];
    if (ids.length) {
      const placeholders = ids.map(() => "?").join(", ");
      const result = await env.DB.prepare(
        "SELECT m.id, m.content, m.type, m.created_at, m.updated_at FROM memories m WHERE m.user_id = ? AND m.id IN (" + placeholders + ") AND NOT EXISTS (SELECT 1 FROM memory_deletions d WHERE d.user_id = m.user_id AND d.memory_id = m.id)"
      ).bind(userId, ...ids).all();
      ownedRows = result.results || [];
    }
    const byId = new Map(ownedRows.map(row => [row.id, row]));
    const memories = matches.flatMap(match => {
      const memoryId = match?.metadata?.memory_id;
      const row = byId.get(memoryId);
      if (!row) return [];
      const parsed = parseMemory(row.content);
      return [{
        id: row.id,
        title: parsed.title,
        detail: parsed.detail,
        score: typeof match.score === "number" ? match.score : null
      }];
    });

    return {
      status: "ok",
      memories,
      trace: {
        retrieval_observed: true,
        retrieval_strategy: "dense_vector",
        retrieval_model: EMBEDDING_MODEL,
        retrieved_memory_ids: memories.map(memory => memory.id),
        retrieval_scores: memories.map(memory => ({ id: memory.id, score: memory.score })),
        indexed_memory_count: sync.indexedCount,
        fresh_index_fallback_count: sync.freshVectors.length,
        corpus_memory_count: sync.corpusCount,
        corpus_truncated: sync.corpusTruncated,
        retrieval_ms: Date.now() - startedAt
      }
    };
  } catch (error) {
    return {
      status: "error",
      memories: [],
      error: String(error?.message || "Memory retrieval failed").slice(0, 240),
      trace: {
        retrieval_observed: false,
        retrieval_strategy: "dense_vector",
        retrieval_model: EMBEDDING_MODEL,
        retrieved_memory_ids: [],
        retrieval_ms: Date.now() - startedAt
      }
    };
  }
}
