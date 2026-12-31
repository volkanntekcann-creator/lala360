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

async function vectorIdForMemoryVersion(memoryId, tenantKey, contentHash) {
  return hashText("lala360:memory-vector:v2:" + tenantKey + ":" + memoryId + ":" + contentHash);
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
  if (!rows.length) return { indexedCount: 0, corpusCount: 0, corpusTruncated, freshVectors: [], syncById: new Map() };

  const syncResult = await env.DB.prepare(
    "SELECT memory_id, content_hash, embedding_model, tenant_key, vector_id FROM memory_vector_sync WHERE user_id = ?"
  ).bind(userId).all();
  const syncById = new Map((syncResult.results || []).map(row => [row.memory_id, row]));
  const pending = [];
  for (const row of rows) {
    const contentHash = await hashText(row.content);
    const previous = syncById.get(row.id);
    if (!previous || previous.content_hash !== contentHash ||
        previous.embedding_model !== EMBEDDING_MODEL || previous.tenant_key !== tenantKey) {
      pending.push({ ...row, contentHash, previous });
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
    const vectorRecords = await Promise.all(batch.map(async (row, index) => ({
      id: await vectorIdForMemoryVersion(row.id, tenantKey, row.contentHash),
      values: vectors[index],
      metadata: { user_key: tenantKey, memory_id: row.id, content_hash: row.contentHash }
    })));

    // Vectorize is not transactional with D1. Every upsert therefore gets a
    // D1 reconciliation step. Versioned IDs ensure stale writes cannot overwrite
    // a newer memory version's vector.
    await env.MEMORY_INDEX.upsert(vectorRecords);
    for (let index = 0; index < batch.length; index++) {
      const row = batch[index];
      const vectorId = vectorRecords[index].id;
      const previous = row.previous;
      let previousVectorId = previous?.vector_id || null;
      if (!previousVectorId && previous?.tenant_key) {
        previousVectorId = await vectorIdForMemory(row.id, previous.tenant_key);
      }
      const now = new Date().toISOString();
      const statements = [];

      if (previousVectorId && previousVectorId !== vectorId) {
        statements.push(env.DB.prepare(
          "INSERT INTO memory_vector_orphan_cleanup (user_id, memory_id, vector_id, status, attempts, next_attempt_at, created_at) VALUES (?, ?, ?, 'pending', 0, ?, ?) ON CONFLICT(vector_id) DO UPDATE SET status = 'pending', attempts = 0, next_attempt_at = excluded.next_attempt_at, lease_until = NULL, lease_token = NULL, last_error_code = NULL, completed_at = NULL"
        ).bind(userId, row.id, previousVectorId, now, now));
      }

      // The conditional INSERT is the fence: if deletion or content mutation won
      // the D1 race, no sync success is recorded for this stale vector.
      statements.push(env.DB.prepare(
        "INSERT INTO memory_vector_sync (user_id, memory_id, content_hash, embedding_model, tenant_key, vector_id, updated_at) SELECT ?, ?, ?, ?, ?, ?, ? WHERE EXISTS (SELECT 1 FROM memories m WHERE m.user_id = ? AND m.id = ? AND m.content = ?) AND NOT EXISTS (SELECT 1 FROM memory_deletions d WHERE d.user_id = ? AND d.memory_id = ?) ON CONFLICT(user_id, memory_id) DO UPDATE SET content_hash = excluded.content_hash, embedding_model = excluded.embedding_model, tenant_key = excluded.tenant_key, vector_id = excluded.vector_id, updated_at = excluded.updated_at"
      ).bind(userId, row.id, row.contentHash, EMBEDDING_MODEL, tenantKey, vectorId, now,
        userId, row.id, row.content, userId, row.id));

      // Re-arm even a previously completed orphan job. This covers the case
      // where cleanup deleted the vector just before a delayed upsert completed.
      statements.push(env.DB.prepare(
        "INSERT INTO memory_vector_orphan_cleanup (user_id, memory_id, vector_id, status, attempts, next_attempt_at, created_at) SELECT ?, ?, ?, 'pending', 0, ?, ? WHERE NOT EXISTS (SELECT 1 FROM memories m WHERE m.user_id = ? AND m.id = ? AND m.content = ?) OR EXISTS (SELECT 1 FROM memory_deletions d WHERE d.user_id = ? AND d.memory_id = ?) ON CONFLICT(vector_id) DO UPDATE SET status = 'pending', attempts = 0, next_attempt_at = excluded.next_attempt_at, lease_until = NULL, lease_token = NULL, last_error_code = NULL, completed_at = NULL"
      ).bind(userId, row.id, vectorId, now, now, userId, row.id, row.content, userId, row.id));

      await env.DB.batch(statements);
      const currentSync = await env.DB.prepare(
        "SELECT vector_id FROM memory_vector_sync WHERE user_id = ? AND memory_id = ?"
      ).bind(userId, row.id).first();
      if (currentSync?.vector_id === vectorId) {
        syncById.set(row.id, {
          memory_id: row.id,
          content_hash: row.contentHash,
          embedding_model: EMBEDDING_MODEL,
          tenant_key: tenantKey,
          vector_id: vectorId
        });
        freshVectors.push({ memoryId: row.id, vector: vectors[index] });
        indexedCount += 1;
      }
    }
  }
  return {
    indexedCount,
    corpusCount: rows.length,
    corpusTruncated,
    freshVectors,
    syncById
  };
}
export async function deleteMemoryVector(index, memoryId, userId, secret, exactVectorId = null) {
  if (!index || typeof index.deleteByIds !== "function" || !memoryId ||
      typeof userId !== "string" || typeof secret !== "string") return false;
  const tenantKey = await hashUserId(userId, secret);
  const vectorId = typeof exactVectorId === "string" && exactVectorId
    ? exactVectorId
    : await vectorIdForMemory(memoryId, tenantKey);
  await index.deleteByIds([vectorId]);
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
      !env?.DB || typeof env.DB.prepare !== "function" || typeof env.DB.batch !== "function" ||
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
      if (typeof memoryId !== "string" || memoryId.length > 128 ||
          typeof match?.id !== "string") continue;

      // A memory ID can have multiple historical vectors after content updates.
      // Only the vector referenced by this user's active D1 sync row is eligible.
      const activeSync = sync.syncById.get(memoryId);
      if (!activeSync) continue;
      const activeVectorId = activeSync.vector_id ||
        (activeSync.tenant_key ? await vectorIdForMemory(memoryId, activeSync.tenant_key) : null);
      if (!activeVectorId || match.id !== activeVectorId) continue;
      if (typeof match.metadata?.content_hash === "string" &&
          match.metadata.content_hash !== activeSync.content_hash) continue;
      matchByMemoryId.set(memoryId, match);
    }
    // Vectorize writes are eventually visible. Rank freshly embedded D1 rows
    // locally so a memory saved moments ago can still be used in this request.
    for (const fresh of sync.freshVectors) {
      // Use the local cosine fallback only when Vectorize has not returned
      // the active generation. Do not replace a valid Vectorize score.
      if (!matchByMemoryId.has(fresh.memoryId)) {
        matchByMemoryId.set(fresh.memoryId, {
          score: cosineSimilarity(queryVector, fresh.vector),
          metadata: { memory_id: fresh.memoryId }
        });
      }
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
