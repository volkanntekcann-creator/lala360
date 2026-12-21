import { readFile, writeFile } from "node:fs/promises";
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

function validateCase(item) {
  if (!item || typeof item.id !== "string" || typeof item.query !== "string" ||
      !Array.isArray(item.memory) || !Array.isArray(item.history)) {
    throw new Error("Eval vakası geçersiz: id, query, memory ve history alanları zorunludur.");
  }
  for (const memory of item.memory) {
    if (!memory || typeof memory.id !== "string" || typeof memory.content !== "string" ||
        typeof memory.active !== "boolean") {
      throw new Error(item.id + ": hafıza kaydı id/content/active alanlarını taşımalıdır.");
    }
  }
}

export async function runWorkerEval(dataset, options = {}) {
  if (!Array.isArray(dataset?.cases) || dataset.cases.length === 0) {
    throw new Error("Dolu bir dataset.cases dizisi gereklidir.");
  }
  const env = options.env ?? process.env;
  const endpoint = parseEndpoint(requiredEnv(env, "LAB_WORKER_URL"));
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
    const started = performance.now();
    const response = await fetchImpl(endpoint, {
      method: "POST",
      redirect: "error",
      headers: {
        Authorization: "Bearer " + token,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        message: item.query,
        history: item.history.map(content => ({ role: "user", content })),
        memories: activeMemories.map(memory => ({
          id: memory.id,
          title: memory.id,
          detail: memory.content
        })),
        include_trace: true
      })
    });
    const latency = Math.max(0, Math.round(performance.now() - started));
    let payload;
    try {
      payload = await response.json();
    } catch {
      throw new Error(item.id + ": Worker geçerli JSON döndürmedi (HTTP " + response.status + ").");
    }
    if (!response.ok || typeof payload?.data?.reply !== "string" || !payload.data.reply.trim()) {
      const code = payload?.error?.code || "WORKER_REQUEST_FAILED";
      throw new Error(item.id + ": Worker isteği başarısız (HTTP " + response.status + ", " + code + ").");
    }

    const trace = payload.data.trace;
    const expectedContextIds = activeMemories.map(memory => memory.id);
    if (!trace || trace.schema_version !== 1 ||
        trace.context_source !== "client_supplied" ||
        !Array.isArray(trace.context_memory_ids) ||
        trace.context_memory_ids.some(id => typeof id !== "string") ||
        JSON.stringify(trace.context_memory_ids) !== JSON.stringify(expectedContextIds) ||
        trace.context_memory_count !== activeMemories.length ||
        !Number.isInteger(trace.history_message_count) ||
        typeof trace.retrieval_observed !== "boolean" ||
        typeof trace.action_observed !== "boolean") {
      throw new Error(item.id + ": Worker trace sözleşmesi eksik, geçersiz veya gönderilen bağlamla tutarsız.");
    }
    traces[item.id] = {
      // Client-supplied context is recorded separately; it is not retrieval evidence.
      retrieved_memory_ids: [],
      context_memory_ids: trace.context_memory_ids,
      answer: payload.data.reply.trim(),
      // Structured actions are not implemented yet; null means unobserved, not "none".
      action: null,
      latency_ms: latency,
      cost_usd: cost,
      action_observed: trace.action_observed === true,
      retrieval_observed: trace.retrieval_observed === true,
      context_source: trace.context_source,
      context_memory_count: trace.context_memory_count,
      history_message_count: trace.history_message_count,
      scoreable: false
    };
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
  console.log("Not: Bu ilk adapter oracle-context baseline üretir; gerçek retrieval ve structured action ölçümü yapmaz.");
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  main().catch(error => { console.error(error.message); process.exitCode = 1; });
}
