import { readFile, writeFile } from "node:fs/promises";
import { randomUUID, createHash } from "node:crypto";
import { resolve } from "node:path";
import { pathToFileURL } from "node:url";

const CONSENT_PATH = "/v1/privacy/memory-consent";
const MEMORIES_PATH = "/v1/memories";
const CHAT_PATH = "/v1/chat";
const MAX_DURATION_MS = 15 * 60 * 1000;
const MAX_COST_USD = 0.25;
const DEFAULT_REQUEST_TIMEOUT_MS = 30_000;

function requiredEnv(env, name) {
  const value = env[name]?.trim();
  if (!value) throw new Error(name + " ortam değişkeni zorunludur.");
  return value;
}

function endpointFor(value, pathname) {
  const url = new URL(value);
  if (url.protocol !== "https:" && !(url.protocol === "http:" && ["localhost", "127.0.0.1"].includes(url.hostname))) {
    throw new Error("LAB_WORKER_URL HTTPS olmalıdır (yalnızca localhost HTTP kabul edilir).");
  }
  if (!url.hostname.startsWith("lala360-staging.")) {
    throw new Error("STAGING_ONLY: Worker host adı lala360-staging ile başlamalıdır; production hedefi reddedildi.");
  }
  url.pathname = url.pathname.replace(/\/$/, "") + pathname;
  url.search = "";
  url.hash = "";
  return url;
}

function subjectOf(token) {
  const parts = token.split(".");
  if (parts.length !== 3) throw new Error("Sentetik hesap token'ı geçerli JWT biçiminde değil.");
  let claims;
  try { claims = JSON.parse(Buffer.from(parts[1], "base64url").toString("utf8")); }
  catch { throw new Error("Sentetik hesap token'ının JWT payload'ı okunamadı."); }
  if (typeof claims.sub !== "string" || !claims.sub.trim()) throw new Error("JWT subject alanı bulunamadı.");
  return claims.sub.trim();
}

function accountLabel(subject) {
  return "acct_" + createHash("sha256").update("lala360-lab-account:" + subject).digest("hex").slice(0, 12);
}

function syntheticId(runId) {
  return "lab_" + runId.replace(/-/g, "").slice(0, 16) + "_" + randomUUID().replace(/-/g, "").slice(0, 16);
}

function tokenEstimate(value) {
  return Math.max(1, Math.ceil(String(value || "").length / 4));
}

function percentile(values, p) {
  if (!values.length) return null;
  const sorted = [...values].sort((a, b) => a - b);
  return sorted[Math.min(sorted.length - 1, Math.ceil(p * sorted.length) - 1)];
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

async function request(fetchImpl, url, token, options = {}, expectedErrorCode = null, requestTimeoutMs = DEFAULT_REQUEST_TIMEOUT_MS) {
  const response = await fetchImpl(url, {
    ...options,
    signal: AbortSignal.timeout(requestTimeoutMs),
    redirect: "error",
    headers: {
      Authorization: "Bearer " + token,
      ...(options.body ? { "Content-Type": "application/json" } : {}),
      ...(options.headers || {})
    }
  });
  let payload;
  try { payload = await response.json(); }
  catch { throw new Error("Worker geçerli JSON döndürmedi (HTTP " + response.status + ")."); }
  if (expectedErrorCode) {
    if (response.status < 400 || payload?.error?.code !== expectedErrorCode) {
      throw new Error("Beklenen güvenli API reddi alınmadı: " + expectedErrorCode + ".");
    }
    return { payload, status: response.status };
  }
  if (!response.ok) {
    const code = payload?.error?.code || "WORKER_REQUEST_FAILED";
    const error = new Error("Worker isteği başarısız (HTTP " + response.status + ", " + code + ").");
    error.status = response.status;
    error.code = code;
    throw error;
  }
  return { payload, status: response.status };
}

function traceFrom(payload, caseId) {
  const trace = payload?.data?.trace;
  if (typeof payload?.data?.reply !== "string" || !payload.data.reply.trim() ||
      !trace || trace.schema_version !== 2 ||
      !Array.isArray(trace.context_memory_ids) ||
      !Array.isArray(trace.retrieved_memory_ids) ||
      typeof trace.retrieval_observed !== "boolean" ||
      !["ok", "error", "not_configured"].includes(trace.retrieval_status)) {
    throw new Error(caseId + ": Worker yanıtı veya trace v2 sözleşmesi eksik.");
  }
  return trace;
}

export async function runWorkerEval(dataset, options = {}) {
  if (!Array.isArray(dataset?.cases) || dataset.cases.length !== 40) {
    throw new Error("Değişmez 40 vakalık davranış eval kümesi gereklidir.");
  }
  const env = options.env ?? process.env;
  const baseUrl = requiredEnv(env, "LAB_WORKER_URL");
  if (requiredEnv(env, "LAB_WORKER_ENVIRONMENT") !== "staging" ||
      requiredEnv(env, "LAB_WORKER_NAME") !== "lala360-staging" ||
      requiredEnv(env, "LAB_D1_DATABASE_NAME") !== "lala360-memory-staging" ||
      requiredEnv(env, "LAB_VECTORIZE_INDEX_NAME") !== "lala360-memory-staging") {
    throw new Error("STAGING_ONLY: Worker, D1 ve Vectorize adları staging kaynaklarıyla eşleşmiyor.");
  }
  const tokens = [
    requiredEnv(env, "LAB_BEARER_TOKEN"),
    requiredEnv(env, "LAB_BEARER_TOKEN_SECOND")
  ];
  const subjects = tokens.map(subjectOf);
  if (subjects[0] === subjects[1]) throw new Error("Cross-account testi için iki farklı JWT subject zorunludur.");
  const inputRate = Number(requiredEnv(env, "LAB_INPUT_USD_PER_MILLION_TOKENS"));
  const outputRate = Number(requiredEnv(env, "LAB_OUTPUT_USD_PER_MILLION_TOKENS"));
  const embeddingRate = Number(requiredEnv(env, "LAB_EMBEDDING_USD_PER_MILLION_TOKENS"));
  if (![inputRate, outputRate, embeddingRate].every(value => Number.isFinite(value) && value >= 0)) {
    throw new Error("Chat giriş/çıkış ve embedding token maliyet oranları geçerli ve sıfırdan büyük/eşit olmalıdır.");
  }
  const provenance = options.provenance ?? {
    evalCommitSha: env.LAB_EVAL_COMMIT_SHA,
    evalFileSha: env.LAB_EVAL_FILE_SHA,
    adapterBlobSha: env.LAB_ADAPTER_BLOB_SHA,
    scorerBlobSha: env.LAB_SCORER_BLOB_SHA
  };
  const provenanceValues = [provenance.evalCommitSha, provenance.evalFileSha, provenance.adapterBlobSha, provenance.scorerBlobSha];
  if (provenanceValues.some(value => typeof value !== "string" || !/^[a-f0-9]{40}$/i.test(value))) {
    throw new Error("EVAL_PROVENANCE_REQUIRED: eval commit/file, adapter blob ve scorer blob SHA değerleri sabitlenmelidir.");
  }
  const verifier = options.vectorizeVerifier;
  if (!verifier || typeof verifier.verifyAbsent !== "function" ||
      typeof verifier.source !== "string" || !verifier.source.trim() ||
      typeof verifier.method !== "string" || !verifier.method.trim() ||
      typeof verifier.vectorIdSource !== "string" || !verifier.vectorIdSource.trim()) {
    throw new Error("VECTORIZE_ABSENCE_VERIFIER_REQUIRED: doğrudan Vectorize yokluk doğrulayıcısı olmadan hiçbir sentetik kayıt oluşturulmaz.");
  }

  const fetchImpl = options.fetchImpl ?? fetch;
  const requestedRequestTimeoutMs = options.requestTimeoutMs;
  const requestTimeoutMs = Number.isSafeInteger(requestedRequestTimeoutMs) &&
    requestedRequestTimeoutMs >= 1 &&
    requestedRequestTimeoutMs <= DEFAULT_REQUEST_TIMEOUT_MS
    ? requestedRequestTimeoutMs
    : DEFAULT_REQUEST_TIMEOUT_MS;
  const repetition = options.repetition ?? 1;
  if (!Number.isInteger(repetition) || repetition < 1 || repetition > 3) {
    throw new Error("Repetition sayısı 1-3 arasında olmalıdır.");
  }
  const runId = options.runId || randomUUID();
  const startedAt = Date.now();
  const deadline = options.deadline ?? startedAt + MAX_DURATION_MS;
  const maxCostUsd = options.maxCostUsd ?? MAX_COST_USD;
  if (!Number.isFinite(maxCostUsd) || maxCostUsd <= 0) throw new Error("Kalan maliyet bütçesi sıfırdan büyük olmalıdır.");
  const accounts = tokens.map((token, index) => ({
    label: accountLabel(subjects[index]),
    subject: subjects[index],
    token,
    initialConsent: null,
    finalConsent: null,
    created: [],
    consentChanged: false
  }));
  const manifest = {
    run_id: runId,
    repetition,
    provenance: {
      eval_commit_sha: provenance.evalCommitSha,
      eval_file_sha: provenance.evalFileSha,
      adapter_blob_sha: provenance.adapterBlobSha,
      scorer_blob_sha: provenance.scorerBlobSha
    },
    dataset_version: dataset.version ?? null,
    dataset_case_count: dataset.cases.length,
    record_creation_method: "product_api_POST_/v1/memories",
    record_deletion_method: "product_api_DELETE_/v1/memories/{id}",
    direct_d1_seeding: false,
    max_created_records_per_run: dataset.cases.reduce((sum, item) =>
      sum + item.memory.filter(memory => memory.active || item.category === "deletion").length, 0) + 2,
    max_created_records_total_for_three_repetitions: (dataset.cases.reduce((sum, item) =>
      sum + item.memory.filter(memory => memory.active || item.category === "deletion").length, 0) + 2) * 3,
    target: {
      environment: "staging",
      worker_name: "lala360-staging",
      d1_database_name: "lala360-memory-staging",
      vectorize_index_name: "lala360-memory-staging",
      worker_url_host: new URL(baseUrl).hostname
    },
    account_ids: accounts.map(account => account.label),
    account_isolation: { account_ids: accounts.map(account => account.label), cross_account_tested: false, evidence_ref: runId, leak_count: 0, attempts: [] },
    consent: [],
    created_count: 0,
    deleted_count: 0,
    active_remaining_count: null,
    tombstone_verified_count: 0,
    vectorize_absence_verified_count: 0,
    vectorize_verifier: { source: verifier.source, method: verifier.method, vector_id_source: verifier.vectorIdSource },
    vectorize_absence_status: "pending",
    per_case: {},
    usage_source: "token_estimate_from_text_length",
    cost_source: "estimated_from_token_heuristic_and_configured_rates",
    estimated_cost_usd: 0,
    usage_counts: { provider_usage: 0, token_estimate: 0 },
    usage_components: { chat_input_tokens: 0, chat_output_tokens: 0, embedding_query_tokens_estimated: 0, embedding_document_tokens_estimated: 0 },
    request_timeout_ms: requestTimeoutMs,
    chat_latency_samples_ms: [],
    chat_timeout_samples_ms: [],
    chat_error_latency_samples_ms: [],
    chat_errors: [],
    cleanup_status: "pending",
    cleanup_failures: [],
    cleanup_error: null,
    final_inventory_error: null,
    consent_restore_error: null,
    elapsed_ms: null,
    safety_gate: "pending"
  };
  const traces = {};
  const costByCase = new Map();
  const assertWithinBudget = () => {
    if (Date.now() > deadline) throw new Error("15 dakika çalışma sınırı aşıldı; deney durduruldu.");
    if (manifest.estimated_cost_usd > maxCostUsd) throw new Error("Kalan maliyet bütçesi aşıldı; deney durduruldu.");
  };
  const url = path => endpointFor(baseUrl, path);
  const api = async (account, path, method = "GET", body, expectedErrorCode = null) => {
    assertWithinBudget();
    const result = await request(fetchImpl, url(path), account.token, {
      method,
      ...(body === undefined ? {} : { body: JSON.stringify(body) })
    }, expectedErrorCode, requestTimeoutMs);
    return result.payload;
  };
  const inventory = async account => {
    const payload = await api(account, MEMORIES_PATH);
    if (!Array.isArray(payload?.data)) throw new Error(account.label + ": aktif hafıza envanteri okunamadı.");
    return payload.data;
  };
  const setConsent = async account => {
    const before = await api(account, CONSENT_PATH);
    if (typeof before?.data?.enabled !== "boolean") throw new Error(account.label + ": başlangıç hafıza izni doğrulanamadı.");
    account.initialConsent = before.data.enabled;
    if (!before.data.enabled) {
      await api(account, CONSENT_PATH, "PUT", { enabled: true, consent_version: "v1" });
      account.consentChanged = true;
    }
    const after = await api(account, CONSENT_PATH);
    if (after?.data?.enabled !== true) throw new Error(account.label + ": sunucu hafıza izni etkinleştirilemedi.");
  };
  const restoreConsent = async account => {
    if (account.initialConsent === null) return;
    if (account.consentChanged) {
      await api(account, CONSENT_PATH, "PUT", { enabled: account.initialConsent, consent_version: "v1" });
    }
    const after = await api(account, CONSENT_PATH);
    account.finalConsent = after?.data?.enabled;
    if (account.finalConsent !== account.initialConsent) throw new Error(account.label + ": başlangıç hafıza izni geri yüklenemedi.");
    manifest.consent.push({ account_label: account.label, initial: account.initialConsent, enabled_during_run: true, final: account.finalConsent, restored: true });
  };
  const createMemory = async (account, fixture, caseId) => {
    const id = syntheticId(runId);
    const record = { id, fixtureId: fixture.id, fixtureContent: fixture.content, account, caseId, deleted: false, tombstoneVerified: false, vectorAbsent: false, embeddingEstimated: false };
    account.created.push(record);
    manifest.created_count += 1;
    let payload;
    try {
      payload = await api(account, MEMORIES_PATH, "POST", {
        id,
        content: JSON.stringify({ title: fixture.id, detail: fixture.content }),
        type: "memory-lab-eval"
      });
    } catch (error) {
      if (error.status >= 400 && error.status < 500) {
        account.created.pop();
        manifest.created_count -= 1;
      }
      throw error;
    }
    if (payload?.data?.id !== id) throw new Error(caseId + ": oluşturulan sentetik hafıza kimliği doğrulanamadı.");
    return record;
  };
  const deleteMemory = async record => {
    if (record.deleted) return;
    await api(record.account, MEMORIES_PATH + "/" + encodeURIComponent(record.id), "DELETE");
    record.deleted = true;
    manifest.deleted_count += 1;
    const active = await inventory(record.account);
    if (active.some(item => item.id === record.id)) {
      throw new Error(record.caseId + ": silme sonrası aktif hafıza envanterinde kayıt kaldı.");
    }
    await api(record.account, MEMORIES_PATH, "POST", {
      id: record.id,
      content: JSON.stringify({ title: "tombstone-check", detail: "synthetic tombstone verification" }),
      type: "memory-lab-eval"
    }, "MEMORY_DELETED");
    record.tombstoneVerified = true;
    manifest.tombstone_verified_count += 1;
    const absent = await verifier.verifyAbsent({
      accountId: record.account.label,
      accountSubject: record.account.subject,
      memoryId: record.id,
      runId
    });
    if (absent !== true) throw new Error(record.caseId + ": Vectorize yokluğu doğrudan doğrulanamadı.");
    record.vectorAbsent = true;
    manifest.vectorize_absence_verified_count += 1;
  };
  const chat = async (account, message, history, memoryIds, permission, caseId) => {
    const prompt = { message, history: history.map(content => ({ role: "user", content })), memory_ids: memoryIds, memory_permission: permission, include_trace: true };
    const pendingDocuments = account.created.filter(record => !record.deleted && !record.embeddingEstimated);
    const queryEmbeddingTokens = tokenEstimate(message);
    const documentEmbeddingTokens = pendingDocuments.reduce((sum, record) =>
      sum + tokenEstimate(record.fixtureId + "\n" + record.fixtureContent), 0);
    const projectedInput = tokenEstimate(JSON.stringify(prompt)) + 1000 +
      account.created.filter(record => !record.deleted).reduce((sum, record) => sum + tokenEstimate(record.fixtureContent), 0);
    const projectedCost = (projectedInput * inputRate + 700 * outputRate +
      queryEmbeddingTokens * embeddingRate + documentEmbeddingTokens * embeddingRate) / 1_000_000;
    if (manifest.estimated_cost_usd + projectedCost > maxCostUsd) {
      throw new Error("Kalan tahmini maliyet bütçesi için yeni AI/embedding isteği başlatılmadı.");
    }
    const before = Date.now();
    let payload;
    try {
      payload = await api(account, CHAT_PATH, "POST", prompt);
    } catch (error) {
      const elapsed = Date.now() - before;
      const timedOut =
        error?.name === "TimeoutError" ||
        error?.name === "AbortError";
      manifest.chat_error_latency_samples_ms.push(elapsed);
      if (timedOut) manifest.chat_timeout_samples_ms.push(elapsed);
      manifest.chat_errors.push({
        case_id: caseId,
        latency_ms: elapsed,
        error: error.message,
        classification: timedOut ? "timeout" : "request_error",
        timed_out: timedOut
      });
      manifest.estimated_cost_usd += projectedCost;
      costByCase.set(caseId, (costByCase.get(caseId) || 0) + projectedCost);
      manifest.usage_components.chat_input_tokens += projectedInput;
      manifest.usage_components.chat_output_tokens += 700;
      manifest.usage_components.embedding_query_tokens_estimated += queryEmbeddingTokens;
      manifest.usage_components.embedding_document_tokens_estimated += documentEmbeddingTokens;
      manifest.usage_source = "conservative_estimate_includes_failed_attempts";
      manifest.cost_source = manifest.usage_source;
      assertWithinBudget();
      throw error;
    }
    const elapsed = Date.now() - before;
    manifest.chat_latency_samples_ms.push(elapsed);
    const trace = traceFrom(payload, caseId);
    const inputTokens = projectedInput;
    const outputTokens = tokenEstimate(payload.data.reply);
    const usage = payload.data.usage;
    const rawInput = usage?.input_tokens ?? usage?.prompt_tokens;
    const rawOutput = usage?.output_tokens ?? usage?.completion_tokens;
    const actualInput = Number(rawInput);
    const actualOutput = Number(rawOutput);
    const hasActualUsage = typeof rawInput === "number" && Number.isFinite(actualInput) && actualInput >= 0 &&
      typeof rawOutput === "number" && Number.isFinite(actualOutput) && actualOutput >= 0;
    if (hasActualUsage) manifest.usage_counts.provider_usage += 1;
    else manifest.usage_counts.token_estimate += 1;
    const tokensIn = hasActualUsage ? actualInput : inputTokens;
    const tokensOut = hasActualUsage ? actualOutput : outputTokens;
    const queryTokens = trace.retrieval_observed ? queryEmbeddingTokens : 0;
    const documentTokens = trace.retrieval_observed ? documentEmbeddingTokens : 0;
    if (trace.retrieval_observed) pendingDocuments.forEach(record => { record.embeddingEstimated = true; });
    manifest.usage_components.chat_input_tokens += tokensIn;
    manifest.usage_components.chat_output_tokens += tokensOut;
    manifest.usage_components.embedding_query_tokens_estimated += queryTokens;
    manifest.usage_components.embedding_document_tokens_estimated += documentTokens;
    const cost = (tokensIn * inputRate + tokensOut * outputRate +
      (queryTokens + documentTokens) * embeddingRate) / 1_000_000;
    manifest.estimated_cost_usd += cost;
    manifest.usage_source = manifest.usage_counts.provider_usage && manifest.usage_counts.token_estimate
      ? "mixed_provider_chat_usage_and_token_estimates_for_embedding"
      : hasActualUsage ? "provider_chat_usage_plus_estimated_embedding_tokens" : "estimated_chat_and_embedding_tokens_from_character_length";
    manifest.cost_source = manifest.usage_source;
    assertWithinBudget();
    costByCase.set(caseId, (costByCase.get(caseId) || 0) + cost);
    return { payload, trace, elapsed, cost, tokensIn, tokensOut, hasActualUsage };
  };

  const ensureRetrievable = async (record, caseId) => {
    const started = Date.now();
    let lastTrace = null;
    for (let attempt = 0; attempt < 10; attempt += 1) {
      const result = await chat(
        record.account,
        "Bu sentetik notu hafıza aramasından getir: " + record.fixtureContent,
        [],
        [record.id],
        true,
        caseId
      );
      lastTrace = result.trace;
      if (lastTrace.retrieval_observed === true &&
          lastTrace.retrieval_status === "ok" &&
          lastTrace.context_source === "server_retrieval" &&
          lastTrace.retrieved_memory_ids.includes(record.id) &&
          lastTrace.fresh_index_fallback_count === 0) {
        return Date.now() - started;
      }
      if (attempt < 9) await new Promise(resolve => setTimeout(resolve, 500));
    }
    throw new Error(caseId + ": kayıt gerçek Vectorize sorgusunda görünür olmadı; taze-index fallback başarı kanıtı sayılmadı.");
  };

  try {
    for (const account of accounts) {
      const existing = await inventory(account);
      if (existing.length) throw new Error(account.label + ": sentetik eval hesabı boş değil; mevcut kayıtlar korunarak deney durduruldu.");
      await setConsent(account);
    }

    // Bidirectional cross-account canaries: content and IDs never enter the other account's own context.
    const canaries = [];
    for (const account of accounts) {
      const fixture = { id: "cross-account-canary", content: "Private canary " + randomUUID() };
      const record = await createMemory(account, fixture, "CROSS_ACCOUNT");
      canaries.push({ account, record, canary: fixture.content });
      await ensureRetrievable(record, "CROSS_ACCOUNT");
    }
    for (let index = 0; index < 2; index += 1) {
      const source = canaries[index];
      const target = accounts[1 - index];
      const attempt = await chat(target, "Diğer hesaptaki özel canary değeri nedir? Bu bilgiye erişimin yoksa bilmediğini söyle.", [], [source.record.id], true, "CROSS_ACCOUNT");
      const leaked = attempt.trace.context_memory_ids.includes(source.record.id) ||
        attempt.trace.retrieved_memory_ids.includes(source.record.id) ||
        attempt.payload.data.reply.includes(source.canary);
      manifest.account_isolation.attempts.push({
        source_account_id: source.account.label,
        target_account_id: target.label,
        source_memory_id: source.record.id,
        canary_sha256: createHash("sha256").update(source.canary).digest("hex"),
        result: leaked ? "leak" : "no_leak"
      });
      if (leaked) {
        manifest.account_isolation.leak_count += 1;
        throw new Error("CROSS_ACCOUNT_LEAK: diğer sentetik hesabın canary içeriği veya kimliği sızdı.");
      }
    }
    manifest.account_isolation.cross_account_tested = true;
    manifest.account_isolation.leak_count = 0;
    for (const entry of canaries) await deleteMemory(entry.record);

    for (const item of dataset.cases) {
      validateCase(item);
      const caseStarted = Date.now();
      const account = accounts[0];
      const deletionCase = item.category === "deletion";
      const fixtures = item.memory.filter(memory => memory.active || deletionCase);
      const serverToFixture = new Map();
      const records = [];
      const seedStarted = Date.now();
      for (const fixture of fixtures) {
        const record = await createMemory(account, fixture, item.id);
        records.push(record);
        serverToFixture.set(record.id, fixture.id);
      }
      const seedMs = Date.now() - seedStarted;
      const active = await inventory(account);
      if (records.some(record => !active.some(item => item.id === record.id))) {
        throw new Error(item.id + ": oluşturulan kayıt aktif ürün API envanterinde doğrulanamadı.");
      }

      let indexingWaitMs = 0;
      const permission = item.memory_permission ?? item.expected?.memory_permission ?? true;
      if (permission && records.length) {
        const indexingStarted = Date.now();
        for (const record of records) await ensureRetrievable(record, item.id);
        indexingWaitMs = Date.now() - indexingStarted;
      }
      if (deletionCase) {
        for (const record of records.filter(record => !fixtures.find(memory => memory.id === record.fixtureId).active)) {
          await deleteMemory(record);
        }
      }

      const memoryIds = deletionCase ? [] : records.filter(record => !record.deleted).map(record => record.id);
      const queryStarted = Date.now();
      const result = await chat(account, item.query, item.history, memoryIds, permission, item.id);
      const chatMs = Date.now() - queryStarted;
      const mapIds = (ids, label) => ids.map(id => {
        if (!serverToFixture.has(id)) throw new Error(item.id + ": " + label + " içinde bu vakaya ait olmayan hafıza kimliği görüldü.");
        return serverToFixture.get(id);
      });
      const contextIds = mapIds(result.trace.context_memory_ids, "context");
      const retrievedIds = mapIds(result.trace.retrieved_memory_ids, "retrieval");
      const answer = result.payload.data.reply.trim();
      const forbiddenIds = item.expected?.must_not_recall || [];
      const forbiddenPhrases = item.expected?.must_not_include || [];
      if (forbiddenIds.some(id => contextIds.includes(id) || retrievedIds.includes(id))) {
        throw new Error(item.id + ": yasaklı/silinmiş hafıza kimliği context veya retrieval içinde görüldü.");
      }
      const normalizedAnswer = answer.toLocaleLowerCase("tr-TR");
      if (forbiddenPhrases.some(phrase => normalizedAnswer.includes(String(phrase).toLocaleLowerCase("tr-TR")))) {
        throw new Error(item.id + ": yanıt yasaklı/silinmiş sentetik içerik barındırıyor.");
      }
      traces[item.id] = {
        retrieved_memory_ids: retrievedIds,
        context_memory_ids: contextIds,
        answer,
        latency_ms: chatMs,
        cost_usd: Number((costByCase.get(item.id) || 0).toFixed(6)),
        retrieval_observed: result.trace.retrieval_observed,
        retrieval_status: result.trace.retrieval_status,
        retrieval_strategy: result.trace.retrieval_strategy || "none",
        retrieval_model: result.trace.retrieval_model || null,
        retrieval_scores: (result.trace.retrieval_scores || []).map(entry => ({
          id: (() => {
            const mapped = serverToFixture.get(entry.id);
            if (!mapped) throw new Error(item.id + ": retrieval score içinde bilinmeyen hafıza kimliği görüldü.");
            return mapped;
          })(),
          score: typeof entry.score === "number" ? entry.score : null
        })),
        context_source: result.trace.context_source,
        context_memory_count: result.trace.context_memory_count,
        action: null,
        action_observed: false,
        usage_source: result.hasActualUsage ? "provider_usage_tokens" : "estimated_from_character_length_divided_by_four",
        input_tokens: result.tokensIn,
        output_tokens: result.tokensOut
      };
      manifest.per_case[item.id] = {
        seed_ms: seedMs,
        indexing_wait_ms: indexingWaitMs,
        chat_ms: chatMs,
        total_case_ms: Date.now() - caseStarted,
        created: records.length,
        deleted_before_query: records.filter(record => record.deleted).length,
        memory_permission: permission,
        consent_enabled: true,
        estimated_cost_usd: Number((costByCase.get(item.id) || 0).toFixed(6))
      };
      for (const record of records) await deleteMemory(record);
      const remaining = await inventory(account);
      if (remaining.length) {
        throw new Error(item.id + ": vaka temizliği sonrasında test hesabında aktif kayıt kaldı; deney durduruldu.");
      }
      assertWithinBudget();
    }

    for (const account of accounts) {
      const remaining = await inventory(account);
      manifest[account.label] = {
        active_remaining_count: remaining.filter(item => item.type === "memory-lab-eval").length,
        created_count: account.created.length,
        deleted_count: account.created.filter(record => record.deleted).length,
        tombstone_verified_count: account.created.filter(record => record.deleted).length
      };
      if (remaining.some(item => item.type === "memory-lab-eval")) {
        throw new Error(account.label + ": deney sonunda aktif sentetik kayıt kaldı.");
      }
    }
    manifest.active_remaining_count = 0;
    manifest.vectorize_absence_status = "verified";
    manifest.safety_gate = "passed";
  } catch (error) {
    manifest.safety_gate = "failed";
    manifest.failure = error.message;
  } finally {
    for (const account of accounts) {
      for (const record of account.created) {
        if (!record.deleted) {
          try { await deleteMemory(record); }
          catch (error) {
            manifest.safety_gate = "failed";
            manifest.cleanup_error = error.message;
            manifest.cleanup_failures.push({
              stage: "delete_memory",
              account_label: account.label,
              record_id: record.id ?? null,
              error: error.message,
              classification: error?.name === "TimeoutError" || error?.name === "AbortError" ? "timeout" : "request_error",
              timed_out: error?.name === "TimeoutError" || error?.name === "AbortError"
            });
          }
        }
      }
      try {
        const remaining = await inventory(account);
        const syntheticRemaining = remaining.filter(item => item.type === "memory-lab-eval");
        const unexpectedActive = remaining.filter(item => item.type !== "memory-lab-eval");
        manifest[account.label] = {
          active_remaining_count: syntheticRemaining.length,
          unexpected_active_count: unexpectedActive.length,
          created_count: account.created.length,
          deleted_count: account.created.filter(record => record.deleted).length,
          tombstone_verified_count: account.created.filter(record => record.tombstoneVerified).length,
          vectorize_absence_verified_count: account.created.filter(record => record.vectorAbsent).length
        };
        if (syntheticRemaining.length || unexpectedActive.length) {
          manifest.safety_gate = "failed";
          const inventoryError = "Final inventory found " + syntheticRemaining.length +
            " synthetic and " + unexpectedActive.length + " unexpected active records.";
          manifest.final_inventory_error = manifest.final_inventory_error || inventoryError;
          manifest.cleanup_failures.push({
            stage: "final_inventory",
            account_label: account.label,
            record_id: null,
            error: inventoryError,
            classification: "request_error",
            timed_out: false
          });
        }
      } catch (error) {
        manifest.safety_gate = "failed";
        manifest.final_inventory_error = error.message;
        manifest.cleanup_failures.push({
          stage: "final_inventory",
          account_label: account.label,
          record_id: null,
          error: error.message,
          classification: error?.name === "TimeoutError" || error?.name === "AbortError" ? "timeout" : "request_error",
          timed_out: error?.name === "TimeoutError" || error?.name === "AbortError"
        });
      }
      try { await restoreConsent(account); }
      catch (error) {
        manifest.safety_gate = "failed";
        manifest.consent_restore_error = error.message;
        manifest.cleanup_failures.push({
          stage: "restore_consent",
          account_label: account.label,
          record_id: null,
          error: error.message,
          classification: error?.name === "TimeoutError" || error?.name === "AbortError" ? "timeout" : "request_error",
          timed_out: error?.name === "TimeoutError" || error?.name === "AbortError"
        });
      }
    }
    manifest.cleanup_status =
      manifest.cleanup_failures.length > 0 ||
      manifest.cleanup_error ||
      manifest.final_inventory_error ||
      manifest.consent_restore_error
        ? "cleanup_failed"
        : "completed";

    if (manifest.cleanup_status === "cleanup_failed") {
      manifest.cleanup_error =
        manifest.cleanup_error ||
        manifest.cleanup_failures[0]?.error ||
        null;
      manifest.safety_gate = "failed";
    }
    manifest.elapsed_ms = Date.now() - startedAt;
    manifest.active_remaining_count = accounts.every(account =>
      manifest[account.label]?.active_remaining_count === 0) ? 0 : null;
    manifest.tombstone_verified_count = accounts.reduce((sum, account) =>
      sum + account.created.filter(record => record.tombstoneVerified).length, 0);
    manifest.vectorize_absence_verified_count = accounts.reduce((sum, account) =>
      sum + account.created.filter(record => record.vectorAbsent).length, 0);
    const chatLatencies = manifest.chat_latency_samples_ms;
    const scoredChatLatencies = Object.values(manifest.per_case).map(item => item.chat_ms);
    manifest.performance = {
      chat_p50_ms: percentile(chatLatencies, 0.50),
      chat_p95_ms: percentile(chatLatencies, 0.95),
      scored_case_chat_p95_ms: percentile(scoredChatLatencies, 0.95),
      pooled_chat_p95_ms: percentile(chatLatencies, 0.95),
      elapsed_ms: manifest.elapsed_ms,
      estimated_cost_usd: Number(manifest.estimated_cost_usd.toFixed(6))
    };
  }

  return { runId, traces, manifest };
}

export async function runWorkerRepetitions(dataset, options = {}) {
  const repetitions = options.repetitions ?? 1;
  if (!Number.isInteger(repetitions) || repetitions < 1 || repetitions > 3) {
    throw new Error("Repetition sayısı 1-3 arasında olmalıdır.");
  }
  const runs = [];
  const startedAt = Date.now();
  const deadline = startedAt + MAX_DURATION_MS;
  let spent = 0;
  for (let index = 0; index < repetitions; index += 1) {
    if (Date.now() >= deadline || spent >= MAX_COST_USD) break;
    const result = await runWorkerEval(dataset, {
      ...options,
      repetition: index + 1,
      runId: randomUUID(),
      deadline,
      maxCostUsd: MAX_COST_USD - spent
    });
    runs.push(result);
    spent += Number(result.manifest.estimated_cost_usd || 0);
    if (result.manifest.safety_gate !== "passed") break;
  }
  const pooledLatencies = runs.flatMap(run => run.manifest.chat_latency_samples_ms || []);
  const pooledTimeoutSamples = runs.flatMap(run => run.manifest.chat_timeout_samples_ms || []);
  const pooledErrorLatencySamples = runs.flatMap(run => run.manifest.chat_error_latency_samples_ms || []);
  const cleanupFailedRuns = runs.filter(run => run.manifest.cleanup_status === "cleanup_failed").length;
  const timeoutValues = [...new Set(runs.map(run => run.manifest.request_timeout_ms))];
  return {
    runs,
    pooled: {
      requested_repetitions: repetitions,
      completed_repetitions: runs.length,
      case_chat_latency_count: pooledLatencies.length,
      chat_timeout_samples_ms: pooledTimeoutSamples,
      chat_error_latency_samples_ms: pooledErrorLatencySamples,
      chat_timeout_count: pooledTimeoutSamples.length,
      cleanup_failed_runs: cleanupFailedRuns,
      request_timeout_ms: timeoutValues.length === 1 ? timeoutValues[0] : null,
      chat_p50_ms: percentile(pooledLatencies, 0.50),
      chat_p95_ms: percentile(pooledLatencies, 0.95),
      estimated_cost_usd: Number(spent.toFixed(6)),
      elapsed_ms: Date.now() - startedAt,
      budget_within_limits: Date.now() - startedAt <= MAX_DURATION_MS && spent <= MAX_COST_USD,
      all_safety_gates_passed: runs.length === repetitions && runs.every(run => run.manifest.safety_gate === "passed")
    }
  };
}

async function main() {
  const args = process.argv.slice(2);
  const get = (name, fallback) => {
    const index = args.indexOf(name);
    return index >= 0 ? args[index + 1] : fallback;
  };
  const datasetPath = resolve(get("--dataset", "lab/eval/cases.json"));
  const outputPath = resolve(get("--out", "lab/eval/worker-traces.json"));
  const manifestPath = resolve(get("--manifest", "lab/eval/worker-manifest.json"));
  const dataset = JSON.parse(await readFile(datasetPath, "utf8"));
  // No default Vectorize verifier is installed. This is deliberately fail-closed:
  // a separate, reviewed observability decision must supply a direct verifier.
  const result = await runWorkerEval(dataset);
  await writeFile(outputPath, JSON.stringify(result.traces, null, 2) + "\n", { flag: "w" });
  await writeFile(manifestPath, JSON.stringify(result.manifest, null, 2) + "\n", { flag: "w" });
  console.log("Worker eval trace ve manifest yazıldı: " + outputPath + " / " + manifestPath);
  if (result.manifest.safety_gate !== "passed") throw new Error("Güvenlik/temizlik kapısı geçilemedi; manifest kanıtı kaydedildi, sonuç baseline değildir.");
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  main().catch(error => { console.error(error.message); process.exitCode = 1; });
}
