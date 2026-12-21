import { readFile, writeFile } from "node:fs/promises";
import { randomUUID } from "node:crypto";
import { resolve } from "node:path";
import { pathToFileURL } from "node:url";

function requiredEnv(env, name) {
  const value = env[name]?.trim();
  if (!value) throw new Error(name + " ortam değişkeni zorunludur.");
  return value;
}

function parseEndpoint(value) {
  const url = new URL(value);
  if (url.protocol !== "https:" && !(url.protocol === "http:" && ["localhost", "127.0.0.1"].includes(url.hostname))) {
    throw new Error("LAB_WORKER_URL HTTPS olmalıdır (yalnızca localhost HTTP kabul edilir).");
  }
  url.pathname = url.pathname.replace(/\/$/, "") + "/v1/chat";
  url.search = "";
  url.hash = "";
  return url;
}

function endpointFor(chatEndpoint, pathname) {
  const url = new URL(chatEndpoint);
  url.pathname = url.pathname.replace(/\/v1\/chat$/, pathname);
  return url;
}

function validateCase(item) {
  if (!item || typeof item.id !== "string" || typeof item.query !== "string" ||
      !Array.isArray(item.memory) || !Array.isArray(item.history)) {
    throw new Error("Eval vakası geçersiz: id, query, memory ve history alanları zorunludur.");
  }
  const ids = new Set();
  for (const memory of item.memory) {
    if (!memory || typeof memory.id !== "string" || typeof memory.content !== "string" ||
        typeof memory.active !== "boolean" || ids.has(memory.id)) {
      throw new Error(item.id + ": hafıza kaydı benzersiz id/content/active alanlarını taşımalıdır.");
    }
    ids.add(memory.id);
  }
  if (item.memory.filter(memory => memory.active).length > 20) {
    throw new Error(item.id + ": Worker API tek istekte en fazla 20 hafıza kimliğini destekler.");
  }
}

async function requestJson(fetchImpl, url, token, options = {}) {
  const response = await fetchImpl(url, {
    ...options,
    redirect: "error",
    headers: {
      Authorization: "Bearer " + token,
      ...(options.body ? { "Content-Type": "application/json" } : {}),
      ...(options.headers || {})
    }
  });
  let payload;
  try {
    payload = await response.json();
  } catch {
    throw new Error("Worker geçerli JSON döndürmedi (HTTP " + response.status + ").");
  }
  if (!response.ok) {
    const code = payload?.error?.code || "WORKER_REQUEST_FAILED";
    const error = new Error("Worker isteği başarısız (HTTP " + response.status + ", " + code + ").");
    error.status = response.status;
    error.code = code;
    throw error;
  }
  return payload;
}

export async function runWorkerEval(dataset, options = {}) {
  if (!Array.isArray(dataset?.cases) || dataset.cases.length === 0) {
    throw new Error("Dolu bir dataset.cases dizisi gereklidir.");
  }
  const env = options.env ?? process.env;
  const endpoint = parseEndpoint(requiredEnv(env, "LAB_WORKER_URL"));
  const memoriesEndpoint = endpointFor(endpoint, "/v1/memories");
  const token = requiredEnv(env, "LAB_BEARER_TOKEN");
  const cost = Number(requiredEnv(env, "LAB_COST_PER_CASE_USD"));
  if (!Number.isFinite(cost) || cost < 0) {
    throw new Error("LAB_COST_PER_CASE_USD sıfır veya pozitif bir sayı olmalıdır.");
  }
  const fetchImpl = options.fetchImpl ?? fetch;
  const traces = {};

  for (const item of dataset.cases) {
    validateCase(item);
    const activeMemories = item.memory.filter(memory => memory.active);
    const serverToDatasetId = new Map();
    const createdIds = [];
    let caseError = null;
    try {
      // Seed synthetic memories into an isolated staging account. The Worker
      // receives IDs only; it resolves content from D1 under the JWT subject.
      for (const memory of activeMemories) {
        // Supply the ID so cleanup is still possible if the create response is lost.
        const serverId = "lab_" + randomUUID().replace(/-/g, "");
        createdIds.push(serverId);
        serverToDatasetId.set(serverId, memory.id);
        let payload;
        try {
          payload = await requestJson(fetchImpl, memoriesEndpoint, token, {
            method: "POST",
            body: JSON.stringify({
              id: serverId,
              content: JSON.stringify({ title: memory.id, detail: memory.content }),
              type: "memory-lab-eval"
            })
          });
        } catch (error) {
          // A 4xx response means the record was not created; never clean up
          // an ID that could belong to an existing account memory.
          if (error.status >= 400 && error.status < 500) {
            createdIds.pop();
            serverToDatasetId.delete(serverId);
          }
          throw error;
        }
        if (payload?.data?.id !== serverId) {
          throw new Error(item.id + ": Worker oluşturulan sentetik hafıza kimliğini doğrulamadı.");
        }
      }

      const started = performance.now();
      const payload = await requestJson(fetchImpl, endpoint, token, {
        method: "POST",
        body: JSON.stringify({
          message: item.query,
          history: item.history.map(content => ({ role: "user", content })),
          memory_ids: createdIds,
          include_trace: true
        })
      });
      const latency = Math.max(0, Math.round(performance.now() - started));
      if (typeof payload?.data?.reply !== "string" || !payload.data.reply.trim()) {
        throw new Error(item.id + ": Worker boş veya geçersiz yanıt döndürdü.");
      }

      const trace = payload.data.trace;
      const validSources = ["server_verified", "server_retrieval", "none"];
      const mapIds = (ids, label) => {
        if (!Array.isArray(ids) || ids.some(id => typeof id !== "string" || !serverToDatasetId.has(id))) {
          throw new Error(item.id + ": Worker " + label + " kimlikleri bu vaka için oluşturulan hafızalarla eşleşmiyor.");
        }
        return ids.map(id => serverToDatasetId.get(id));
      };
      if (!trace || trace.schema_version !== 2 ||
          !validSources.includes(trace.context_source) ||
          !Number.isInteger(trace.context_memory_count) ||
          !Number.isInteger(trace.history_message_count) ||
          typeof trace.retrieval_observed !== "boolean" ||
          typeof trace.action_observed !== "boolean" ||
          !["ok", "error", "not_configured"].includes(trace.retrieval_status)) {
        throw new Error(item.id + ": Worker trace v2 sözleşmesi eksik veya geçersiz.");
      }
      const contextIds = mapIds(trace.context_memory_ids, "context");
      const retrievedIds = mapIds(trace.retrieved_memory_ids, "retrieval");
      if (trace.context_memory_count !== contextIds.length ||
          (trace.retrieval_observed && (trace.context_source !== "server_retrieval" ||
            trace.retrieval_status !== "ok" || JSON.stringify(contextIds) !== JSON.stringify(retrievedIds))) ||
          (!trace.retrieval_observed && trace.context_source === "server_retrieval")) {
        throw new Error(item.id + ": Worker trace sayıları veya retrieval durumu tutarsız.");
      }
      const retrievalScores = Array.isArray(trace.retrieval_scores)
        ? trace.retrieval_scores.map(score => {
            const mappedId = serverToDatasetId.get(score.id);
            if (!mappedId) throw new Error(item.id + ": Worker retrieval score kimliği vaka verisiyle eşleşmiyor.");
            return { id: mappedId, score: typeof score.score === "number" ? score.score : null };
          })
        : [];

      traces[item.id] = {
        retrieved_memory_ids: retrievedIds,
        context_memory_ids: contextIds,
        answer: payload.data.reply.trim(),
        action: null,
        latency_ms: latency,
        cost_usd: cost,
        action_observed: trace.action_observed === true,
        retrieval_observed: trace.retrieval_observed === true,
        retrieval_status: trace.retrieval_status,
        retrieval_strategy: trace.retrieval_strategy || "none",
        retrieval_model: trace.retrieval_model || null,
        retrieval_scores: retrievalScores,
        context_source: trace.context_source,
        context_memory_count: trace.context_memory_count,
        history_message_count: trace.history_message_count,
        scoreable: false
      };
    } catch (error) {
      caseError = error;
    } finally {
      // The deletion ledger makes cleanup permanent and idempotent. A cleanup
      // failure must fail the run rather than leave synthetic memories behind.
      const cleanupErrors = [];
      for (const id of createdIds.reverse()) {
        try {
          await requestJson(fetchImpl, new URL(encodeURIComponent(id), memoriesEndpoint.toString().replace(/\/$/, "") + "/"), token, {
            method: "DELETE"
          });
        } catch (cleanupError) {
          cleanupErrors.push(cleanupError.message);
        }
      }
      if (cleanupErrors.length) {
        throw new Error(item.id + ": sentetik hafıza temizlenemedi: " + cleanupErrors.join("; "));
      }
    }
    if (caseError) throw caseError;
  }
  return traces;
}

async function main() {
  const args = process.argv.slice(2);
  const get = (name, fallback) => {
    const index = args.indexOf(name);
    return index >= 0 ? args[index + 1] : fallback;
  };
  const datasetPath = resolve(get("--dataset", "lab/eval/cases.json"));
  const outputPath = resolve(get("--out", "lab/eval/worker-traces.json"));
  const dataset = JSON.parse(await readFile(datasetPath, "utf8"));
  const traces = await runWorkerEval(dataset);
  await writeFile(outputPath, JSON.stringify(traces, null, 2) + "\n", { flag: "w" });
  console.log("Worker eval trace yazıldı: " + outputPath + " (" + Object.keys(traces).length + " vaka)");
  console.log("Not: Adapter D1'de sentetik kayıtlar oluşturur/siler. Vectorize etkinse gerçek server-side retrieval kimliklerini kaydeder; action gözlemi olmadığı için scoreable=false kalır.");
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  main().catch(error => { console.error(error.message); process.exitCode = 1; });
}
