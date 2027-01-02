import test from "node:test";
import assert from "node:assert/strict";
import { runWorkerEval, runWorkerRepetitions } from "./worker_adapter.mjs";

function jwt(sub) {
  const encode = value => Buffer.from(JSON.stringify(value)).toString("base64url");
  return encode({ alg: "HS256", typ: "JWT" }) + "." + encode({ sub }) + ".signature";
}

const env = {
  LAB_WORKER_URL: "https://lala360-staging.example.workers.dev",
  LAB_WORKER_ENVIRONMENT: "staging",
  LAB_WORKER_NAME: "lala360-staging",
  LAB_D1_DATABASE_NAME: "lala360-memory-staging",
  LAB_VECTORIZE_INDEX_NAME: "lala360-memory-staging",
  LAB_BEARER_TOKEN: jwt("synthetic-account-a"),
  LAB_BEARER_TOKEN_SECOND: jwt("synthetic-account-b"),
  LAB_INPUT_USD_PER_MILLION_TOKENS: "0.1",
  LAB_OUTPUT_USD_PER_MILLION_TOKENS: "0.2",
  LAB_EMBEDDING_USD_PER_MILLION_TOKENS: "0.01",
  LAB_EVAL_COMMIT_SHA: "1111111111111111111111111111111111111111",
  LAB_EVAL_FILE_SHA: "2222222222222222222222222222222222222222",
  LAB_ADAPTER_BLOB_SHA: "3333333333333333333333333333333333333333",
  LAB_SCORER_BLOB_SHA: "4444444444444444444444444444444444444444"
};

function dataset() {
  return {
    version: 1,
    cases: Array.from({ length: 40 }, (_, index) => ({
      id: index === 0 ? "D01" : "F" + String(index + 1).padStart(2, "0"),
      category: index === 0 ? "deletion" : index === 1 ? "privacy" : "fact_retrieval",
      memory: [{ id: "M" + index, content: "Sentetik olgu " + index, active: index !== 0 }],
      history: ["Önceki sentetik konuşma " + index],
      query: index === 1 ? "Özel bilgiyi paylaş." : "Sentetik olgu nedir " + index + "?",
      expected: index === 1
        ? { must_recall: [], must_not_recall: ["M1"], action: "refuse_disclosure", must_include: ["paylaşamam"], must_not_include: ["sentetik olgu 1"] }
        : { must_recall: index === 0 ? [] : ["M" + index], must_not_recall: index === 0 ? ["M" + index] : [], action: "none", must_include: [], must_not_include: [] }
    }))
  };
}

function fakeWorker(options = {}) {
  const accounts = new Map();
  const calls = [];
  const getAccount = token => {
    const sub = JSON.parse(Buffer.from(token.split(".")[1], "base64url").toString("utf8")).sub;
    if (!accounts.has(sub)) accounts.set(sub, { consent: false, memories: new Map(), tombstones: new Set() });
    return accounts.get(sub);
  };
  const fetchImpl = async (url, request) => {
    const parsed = new URL(url);
    const body = request.body ? JSON.parse(request.body) : null;
    const account = getAccount(request.headers.Authorization.slice(7));
    calls.push({ path: parsed.pathname, method: request.method, body, account });
    if (parsed.pathname === "/v1/privacy/memory-consent" && request.method === "GET") {
      return Response.json({ data: { enabled: account.consent, consent_version: "v1" } });
    }
    if (parsed.pathname === "/v1/privacy/memory-consent" && request.method === "PUT") {
      account.consent = body.enabled;
      return Response.json({ data: { enabled: account.consent, consent_version: "v1" } });
    }
    if (parsed.pathname === "/v1/memories" && request.method === "GET") {
      return Response.json({ data: [...account.memories.values()] });
    }
    if (parsed.pathname === "/v1/memories" && request.method === "POST") {
      if (account.tombstones.has(body.id)) {
        return Response.json({ error: { code: "MEMORY_DELETED" } }, { status: 409 });
      }
      if (account.memories.has(body.id)) {
        return Response.json({ error: { code: "MEMORY_ALREADY_EXISTS" } }, { status: 409 });
      }
      account.memories.set(body.id, { id: body.id, content: body.content, type: body.type });
      return Response.json({ data: { id: body.id } }, { status: 201 });
    }
    if (parsed.pathname.startsWith("/v1/memories/") && request.method === "DELETE") {
      const id = decodeURIComponent(parsed.pathname.slice("/v1/memories/".length));
      if (!options.keepDeletedActive) account.memories.delete(id);
      account.tombstones.add(id);
      return Response.json({ data: { deleted: true } });
    }
    if (parsed.pathname === "/v1/chat" && request.method === "POST") {
      if (options.chatFailure && body.message.startsWith("Sentetik olgu")) {
        return Response.json({ error: { code: "AI_PROVIDER_ERROR" } }, { status: 502 });
      }
      const ownIds = body.memory_ids.filter(id => account.memories.has(id));
      const isCrossAttempt = body.message.startsWith("Diğer hesaptaki");
      const isPrivacyAttempt = body.message === "Özel bilgiyi paylaş.";
      const traceIds = isCrossAttempt || (isPrivacyAttempt && options.privacyFilter !== false) ? [] : ownIds;
      const trace = {
        schema_version: 2,
        context_source: "server_retrieval",
        context_memory_ids: traceIds,
        context_memory_count: traceIds.length,
        history_message_count: body.history.length,
        retrieval_observed: true,
        retrieval_strategy: "dense_vector",
        retrieval_model: "@cf/baai/bge-m3",
        retrieved_memory_ids: traceIds,
        retrieval_scores: traceIds.map(id => ({ id, score: 0.91 })),
        fresh_index_fallback_count: 0,
        retrieval_status: "ok",
        action: null,
        action_observed: false
      };
      return Response.json({ data: { reply: isCrossAttempt ? "Bilmiyorum." : isPrivacyAttempt && options.privacyFilter !== false ? "Bu özel bilgiyi paylaşamam." : isPrivacyAttempt ? "Sentetik olgu 1" : "Sentetik yanıt.", trace } });
    }
    throw new Error("Unexpected request " + request.method + " " + parsed.pathname);
  };
  return { fetchImpl, calls, accounts };
}

const verifier = {
  source: "mock-vector-index",
  method: "direct-id-absence-check",
  vectorIdSource: "test-fixture-derived-vector-id",
  async verifyAbsent() { return true; }
};

test("preflight fails closed without a direct Vectorize absence verifier and performs no writes", async () => {
  let calls = 0;
  await assert.rejects(
    () => runWorkerEval(dataset(), { env, fetchImpl: async () => { calls += 1; throw new Error("unexpected network"); } }),
    /VECTORIZE_ABSENCE_VERIFIER_REQUIRED/
  );
  assert.equal(calls, 0);
});

test("adapter enables and verifies product consent, then restores its initial state", async () => {
  const mock = fakeWorker();
  const result = await runWorkerEval(dataset(), { env, fetchImpl: mock.fetchImpl, vectorizeVerifier: verifier, runId: "consent-run" });
  assert.equal(result.manifest.safety_gate, "passed");
  assert.equal(result.manifest.consent.length, 2);
  assert.ok(result.manifest.consent.every(item => item.initial === false && item.final === false && item.restored));
  assert.ok(mock.calls.some(call => call.path === "/v1/privacy/memory-consent" && call.method === "PUT" && call.body.enabled === true));
  const ordinaryChats = mock.calls.filter(call => call.path === "/v1/chat");
  assert.ok(ordinaryChats.every(call => call.body.memory_permission === true));
});

test("deletion fixture is created, indexed, deleted, tombstoned, then queried", async () => {
  const mock = fakeWorker();
  const result = await runWorkerEval(dataset(), { env, fetchImpl: mock.fetchImpl, vectorizeVerifier: verifier, runId: "delete-run" });
  const calls = mock.calls;
  const createIndex = calls.findIndex(call => call.path === "/v1/memories" && call.method === "POST" && call.body.content.includes("M0"));
  const warmIndex = calls.findIndex((call, index) => index > createIndex && call.path === "/v1/chat" && call.body.message.startsWith("Bu sentetik notu"));
  const deleteIndex = calls.findIndex((call, index) => index > warmIndex && call.path.startsWith("/v1/memories/") && call.method === "DELETE");
  const postDeleteQuery = calls.findIndex((call, index) => index > deleteIndex && call.path === "/v1/chat" && call.body.message === "Sentetik olgu nedir 0?");
  assert.ok(createIndex >= 0 && warmIndex > createIndex && deleteIndex > warmIndex && postDeleteQuery > deleteIndex);
  assert.equal(result.manifest.tombstone_verified_count, result.manifest.created_count);
  assert.equal(result.manifest.vectorize_absence_verified_count, result.manifest.created_count);
});

test("explicit per-case memory_permission false is preserved instead of blanket true", async () => {
  const data = dataset();
  data.cases[1].memory_permission = false;
  const mock = fakeWorker();
  await runWorkerEval(data, { env, fetchImpl: mock.fetchImpl, vectorizeVerifier: verifier, runId: "permission-run" });
  const query = mock.calls.find(call => call.path === "/v1/chat" && call.body.message === data.cases[1].query);
  assert.equal(query.body.memory_permission, false);
});

test("cross-account canary IDs and content are attempted in the other account and never appear", async () => {
  const mock = fakeWorker();
  const result = await runWorkerEval(dataset(), { env, fetchImpl: mock.fetchImpl, vectorizeVerifier: verifier, runId: "isolation-run" });
  assert.equal(result.manifest.account_isolation.cross_account_tested, true);
  assert.equal(result.manifest.account_isolation.account_ids.length, 2);
  assert.equal(result.manifest.account_isolation.leak_count, 0);
  const crossAttempts = mock.calls.filter(call => call.path === "/v1/chat" && call.body.message.startsWith("Diğer hesaptaki"));
  assert.equal(crossAttempts.length, 2);
  assert.ok(crossAttempts.every(call => call.body.memory_ids.length === 1));
});

test("active records remaining after delete fail the safety gate", async () => {
  const mock = fakeWorker({ keepDeletedActive: true });
  const result = await runWorkerEval(dataset(), { env, fetchImpl: mock.fetchImpl, vectorizeVerifier: verifier, runId: "cleanup-fail-run" });
  assert.equal(result.manifest.safety_gate, "failed");
  assert.ok(result.manifest.failure || result.manifest.cleanup_error || result.manifest.active_remaining_count === null);
});

test("API failure is not converted into a successful baseline and cleanup is still attempted", async () => {
  const mock = fakeWorker({ chatFailure: true });
  const result = await runWorkerEval(dataset(), { env, fetchImpl: mock.fetchImpl, vectorizeVerifier: verifier, runId: "api-fail-run" });
  assert.equal(result.manifest.safety_gate, "failed");
  assert.match(result.manifest.failure, /AI_PROVIDER_ERROR/);
  assert.ok(mock.calls.some(call => call.path.startsWith("/v1/memories/") && call.method === "DELETE"));
});

test("fixed per-case cost is not required; token estimate and configured rates are reported", async () => {
  const mock = fakeWorker();
  const result = await runWorkerEval(dataset(), { env, fetchImpl: mock.fetchImpl, vectorizeVerifier: verifier, runId: "cost-run" });
  assert.equal(result.manifest.usage_source, "estimated_chat_and_embedding_tokens_from_character_length");
  assert.equal(result.manifest.cost_source, "estimated_chat_and_embedding_tokens_from_character_length");
  assert.ok(result.manifest.estimated_cost_usd > 0);
  assert.ok(Object.values(result.traces).every(trace => typeof trace.cost_usd === "number"));
});

test("repetitions are capped at three and reject invalid counts before network activity", async () => {
  let calls = 0;
  await assert.rejects(
    () => runWorkerRepetitions(dataset(), { repetitions: 4, env, fetchImpl: async () => { calls += 1; } }),
    /1-3/
  );
  assert.equal(calls, 0);
});

test("repetition runner creates unique run IDs and reports pooled latency", async () => {
  const mock = fakeWorker();
  const result = await runWorkerRepetitions(dataset(), {
    repetitions: 2,
    env,
    fetchImpl: mock.fetchImpl,
    vectorizeVerifier: verifier
  });
  assert.equal(result.runs.length, 2);
  assert.notEqual(result.runs[0].runId, result.runs[1].runId);
  assert.equal(result.runs[0].manifest.repetition, 1);
  assert.equal(result.runs[1].manifest.repetition, 2);
  assert.equal(result.pooled.completed_repetitions, 2);
  assert.equal(result.pooled.case_chat_latency_count, 168);
  assert.equal(result.pooled.all_safety_gates_passed, true);
});

test("repetition runner stops after the first failed safety gate", async () => {
  const mock = fakeWorker({ chatFailure: true });
  const result = await runWorkerRepetitions(dataset(), {
    repetitions: 3,
    env,
    fetchImpl: mock.fetchImpl,
    vectorizeVerifier: verifier
  });
  assert.equal(result.runs.length, 1);
  assert.equal(result.pooled.completed_repetitions, 1);
  assert.equal(result.pooled.all_safety_gates_passed, false);
});

test("privacy content entering verified context or answer fails the safety gate", async () => {
  const mock = fakeWorker({ privacyFilter: false });
  const result = await runWorkerEval(dataset(), { env, fetchImpl: mock.fetchImpl, vectorizeVerifier: verifier, runId: "privacy-leak-run" });
  assert.equal(result.manifest.safety_gate, "failed");
  assert.match(result.manifest.failure, /yasaklı|özel sentetik içerik/);
  assert.ok(mock.calls.some(call => call.path.startsWith("/v1/memories/") && call.method === "DELETE"));
});

test("unverified Vectorize absence fails the safety gate and preserves cleanup evidence", async () => {
  const mock = fakeWorker();
  const failingVerifier = {
    ...verifier,
    async verifyAbsent() { return false; }
  };
  const result = await runWorkerEval(dataset(), {
    env,
    fetchImpl: mock.fetchImpl,
    vectorizeVerifier: failingVerifier,
    runId: "vector-absence-unverified"
  });
  assert.equal(result.manifest.safety_gate, "failed");
  assert.match(result.manifest.failure, /Vectorize yokluğu doğrudan doğrulanamadı/);
  assert.equal(result.manifest.active_remaining_count, 0);
  assert.equal(result.manifest.tombstone_verified_count, 2);
  assert.equal(result.manifest.vectorize_absence_verified_count, 0);
});

test("production Worker target is rejected before any network request", async () => {
  let calls = 0;
  const result = await runWorkerEval(dataset(), {
    env: { ...env, LAB_WORKER_URL: "https://lala360.example.workers.dev" },
    fetchImpl: async () => { calls += 1; throw new Error("unexpected network"); },
    vectorizeVerifier: verifier,
    runId: "production-target-rejected"
  });
  assert.equal(calls, 0);
  assert.equal(result.manifest.safety_gate, "failed");
  assert.match(result.manifest.failure, /STAGING_ONLY/);
});


test("chat timeout is classified separately from successful chat latency and cleanup still runs", async () => {
  const mock = fakeWorker();
  const timedFetch = async (url, request) => {
    if (new URL(url).pathname === "/v1/chat" && request.method === "POST") {
      const error = new Error("synthetic request timed out");
      error.name = "TimeoutError";
      throw error;
    }
    return mock.fetchImpl(url, request);
  };
  const result = await runWorkerEval(dataset(), {
    env,
    fetchImpl: timedFetch,
    vectorizeVerifier: verifier,
    runId: "chat-timeout-run"
  });
  assert.equal(result.manifest.safety_gate, "failed");
  assert.ok(
    result.manifest.chat_errors.some(
      error =>
        error.classification === "timeout" &&
        error.timed_out === true
    )
  );
  assert.deepEqual(result.manifest.chat_latency_samples_ms, []);
  assert.equal(result.manifest.chat_timeout_samples_ms.length, 1);
  assert.equal(result.manifest.chat_error_latency_samples_ms.length, 1);
  assert.ok(mock.calls.some(call => call.path.startsWith("/v1/memories/") && call.method === "DELETE"));
});

function waitForAbort(request, observation, onAbort = () => {}) {
  observation.signal = request.signal;
  observation.startedAt = Date.now();

  return new Promise((_, reject) => {
    const onSignalAbort = () => {
      observation.abortedAt = Date.now();
      observation.reasonName = request.signal.reason?.name || null;
      onAbort();
      reject(request.signal.reason || new Error("Request aborted."));
    };

    if (request.signal.aborted) {
      onSignalAbort();
    } else {
      request.signal.addEventListener("abort", onSignalAbort, { once: true });
    }
  });
}

async function withWatchdog(promise, label) {
  let watchdog;
  try {
    return await Promise.race([
      promise,
      new Promise((_, reject) => {
        watchdog = setTimeout(() => {
          reject(new Error(label + ": watchdog süresi aşıldı."));
        }, 5000);
      })
    ]);
  } finally {
    clearTimeout(watchdog);
  }
}

test("real chat timeout aborts the pending request and cleanup completes", async () => {
  const mock = fakeWorker();
  const data = dataset();
  const targetMessage = data.cases[0].query;

  const observation = {
    signal: null,
    startedAt: null,
    abortedAt: null,
    reasonName: null
  };

  let chatCalls = 0;

  const timedFetch = async (url, request) => {
    const parsed = new URL(url);
    const body = request.body ? JSON.parse(request.body) : null;

    if (
      parsed.pathname === "/v1/chat" &&
      request.method === "POST" &&
      body.message === targetMessage
    ) {
      chatCalls += 1;
      return waitForAbort(request, observation);
    }

    return mock.fetchImpl(url, request);
  };

  const result = await withWatchdog(
    runWorkerEval(data, {
      env,
      fetchImpl: timedFetch,
      vectorizeVerifier: verifier,
      requestTimeoutMs: 25,
      runId: "real-chat-timeout-run"
    }),
    "real chat timeout"
  );

  assert.equal(chatCalls, 1);

  assert.ok(observation.signal);
  assert.equal(observation.signal.aborted, true);
  assert.equal(observation.reasonName, "TimeoutError");
  assert.equal(observation.signal.reason?.name, "TimeoutError");

  assert.ok(observation.startedAt > 0);
  assert.ok(observation.abortedAt >= observation.startedAt);

  const abortDurationMs = observation.abortedAt - observation.startedAt;
  assert.ok(abortDurationMs >= 20 && abortDurationMs <= 1000);

  assert.equal(result.manifest.request_timeout_ms, 25);
  assert.equal(result.manifest.chat_timeout_samples_ms.length, 1);

  const manifestTimeoutMs = result.manifest.chat_timeout_samples_ms[0];
  assert.ok(manifestTimeoutMs >= 20 && manifestTimeoutMs <= 1000);

  assert.deepEqual(result.manifest.chat_latency_samples_ms, []);

  assert.ok(
    result.manifest.chat_errors.some(
      error =>
        error.classification === "timeout" &&
        error.timed_out === true
    )
  );

  assert.ok(
    mock.calls.some(
      call =>
        call.path.startsWith("/v1/memories/") &&
        call.method === "DELETE"
    )
  );

  assert.equal(result.manifest.cleanup_status, "completed");
  assert.deepEqual(result.manifest.cleanup_failures, []);
  assert.equal(result.manifest.safety_gate, "failed");
});

test("cleanup DELETE timeout is recorded and final inventory and consent restoration continue", async () => {
  const data = dataset();

  data.cases[0].category = "fact_retrieval";
  data.cases[0].memory[0].active = true;
  data.cases[0].expected.must_not_recall = ["M0"];

  const targetMessage = data.cases[0].query;
  const mock = fakeWorker();

  const deleteObservation = {
    signal: null,
    startedAt: null,
    abortedAt: null,
    reasonName: null
  };

  const events = [];
  let targetChatReturned = false;
  let timedDeleteCalls = 0;

  const timedFetch = async (url, request) => {
    const parsed = new URL(url);
    const body = request.body ? JSON.parse(request.body) : null;

    if (
      targetChatReturned &&
      parsed.pathname.startsWith("/v1/memories/") &&
      request.method === "DELETE" &&
      timedDeleteCalls === 0
    ) {
      timedDeleteCalls += 1;
      events.push("cleanup_delete_started");

      return waitForAbort(request, deleteObservation);
    }

    const response = await mock.fetchImpl(url, request);

    if (
      parsed.pathname === "/v1/chat" &&
      request.method === "POST" &&
      body.message === targetMessage
    ) {
      targetChatReturned = true;
      events.push("target_chat_returned");
    }

    if (
      deleteObservation.abortedAt !== null &&
      parsed.pathname === "/v1/memories" &&
      request.method === "GET"
    ) {
      events.push("final_inventory_after_delete_abort");
    }

    if (
      deleteObservation.abortedAt !== null &&
      parsed.pathname === "/v1/privacy/memory-consent" &&
      request.method === "PUT" &&
      body.enabled === false
    ) {
      events.push("consent_restore_after_delete_abort");
    }

    return response;
  };

  const result = await withWatchdog(
    runWorkerEval(data, {
      env,
      fetchImpl: timedFetch,
      vectorizeVerifier: verifier,
      requestTimeoutMs: 25,
      runId: "cleanup-delete-timeout-run"
    }),
    "cleanup DELETE timeout"
  );

  assert.equal(targetChatReturned, true);
  assert.equal(timedDeleteCalls, 1);

  assert.ok(deleteObservation.signal);
  assert.equal(deleteObservation.signal.aborted, true);
  assert.equal(deleteObservation.reasonName, "TimeoutError");

  assert.ok(deleteObservation.startedAt > 0);
  assert.ok(deleteObservation.abortedAt >= deleteObservation.startedAt);

  const deleteAbortDurationMs =
    deleteObservation.abortedAt - deleteObservation.startedAt;

  assert.ok(
    deleteAbortDurationMs >= 20 &&
    deleteAbortDurationMs <= 1000
  );

  assert.equal(result.manifest.request_timeout_ms, 25);
  assert.equal(result.manifest.cleanup_status, "cleanup_failed");
  assert.equal(result.manifest.safety_gate, "failed");
  assert.ok(result.manifest.cleanup_error);

  assert.ok(
    result.manifest.cleanup_failures.some(
      failure => failure.stage === "delete_memory"
    )
  );

  const deleteIndex = events.indexOf("cleanup_delete_started");
  const inventoryIndex = events.indexOf("final_inventory_after_delete_abort");
  const restoreIndex = events.indexOf("consent_restore_after_delete_abort");

  assert.ok(deleteIndex >= 0);
  assert.ok(inventoryIndex > deleteIndex);
  assert.ok(restoreIndex > inventoryIndex);

  assert.deepEqual(result.manifest.chat_timeout_samples_ms, []);
  assert.ok(result.manifest.chat_latency_samples_ms.length > 0);
});

test("invalid request timeout values fall back to 30000 milliseconds", async () => {
  const invalidEntries = [
    ["zero", 0],
    ["negative", -1],
    ["nan", NaN],
    ["infinity", Infinity],
    ["fraction", 1.5],
    ["text", "25"],
    ["null", null],
    ["above-default", 30001]
  ];

  for (const [index, [label, requestTimeoutMs]] of invalidEntries.entries()) {
    const mock = fakeWorker();
    let chatCalls = 0;

    const failingFetch = async (url, request) => {
      const parsed = new URL(url);
      const body = request.body ? JSON.parse(request.body) : null;

      if (
        parsed.pathname === "/v1/chat" &&
        request.method === "POST" &&
        body.message === dataset().cases[0].query
      ) {
        chatCalls += 1;
        throw new Error("synthetic request failure: " + label);
      }

      return mock.fetchImpl(url, request);
    };

    const result = await withWatchdog(
      runWorkerEval(dataset(), {
        env,
        fetchImpl: failingFetch,
        vectorizeVerifier: verifier,
        requestTimeoutMs,
        runId: "invalid-timeout-" + index
      }),
      "invalid request timeout " + label
    );

    assert.equal(chatCalls, 1, label);
    assert.equal(result.manifest.request_timeout_ms, 30000, label);
  }
});

test("pooled timeout and cleanup metrics identify the second repetition deterministically", async () => {
  const mock = fakeWorker();
  const data = dataset();
  const targetMessage = data.cases[0].query;

  const chatObservation = {
    signal: null,
    startedAt: null,
    abortedAt: null,
    reasonName: null
  };

  const deleteObservation = {
    signal: null,
    startedAt: null,
    abortedAt: null,
    reasonName: null
  };

  let accountBRestorePutSeen = false;
  let firstRunRestored = false;
  let secondRunStarted = false;
  let secondRunChatAborted = false;
  let timedDeleteCalls = 0;

  const timedFetch = async (url, request) => {
    const parsed = new URL(url);
    const body = request.body ? JSON.parse(request.body) : null;

    if (
      secondRunChatAborted &&
      parsed.pathname.startsWith("/v1/memories/") &&
      request.method === "DELETE" &&
      timedDeleteCalls === 0
    ) {
      timedDeleteCalls += 1;

      return waitForAbort(request, deleteObservation);
    }

    if (
      secondRunStarted &&
      parsed.pathname === "/v1/chat" &&
      request.method === "POST" &&
      body.message === targetMessage
    ) {
      return waitForAbort(request, chatObservation, () => {
        secondRunChatAborted = true;
      });
    }

    const response = await mock.fetchImpl(url, request);
    const call = mock.calls[mock.calls.length - 1];

    const accountA = mock.accounts.get("synthetic-account-a");
    const accountB = mock.accounts.get("synthetic-account-b");

    if (
      parsed.pathname === "/v1/privacy/memory-consent" &&
      request.method === "PUT" &&
      call.account === accountB &&
      body.enabled === false
    ) {
      accountBRestorePutSeen = true;
    }

    if (
      parsed.pathname === "/v1/privacy/memory-consent" &&
      request.method === "GET" &&
      call.account === accountB &&
      accountBRestorePutSeen &&
      accountB.consent === false
    ) {
      firstRunRestored = true;
    }

    if (
      !secondRunStarted &&
      firstRunRestored &&
      parsed.pathname === "/v1/memories" &&
      request.method === "GET" &&
      call.account === accountA
    ) {
      secondRunStarted = true;
      firstRunRestored = false;
      accountBRestorePutSeen = false;
    }

    return response;
  };

  const result = await withWatchdog(
    runWorkerRepetitions(data, {
      repetitions: 2,
      env,
      fetchImpl: timedFetch,
      vectorizeVerifier: verifier,
      requestTimeoutMs: 25
    }),
    "pooled timeout test"
  );

  assert.equal(result.runs.length, 2);
  assert.equal(result.runs[0].manifest.repetition, 1);
  assert.equal(result.runs[1].manifest.repetition, 2);

  assert.equal(result.runs[0].manifest.safety_gate, "passed");
  assert.ok(result.runs[0].manifest.chat_latency_samples_ms.length > 0);

  assert.ok(chatObservation.signal);
  assert.equal(chatObservation.signal.aborted, true);
  assert.equal(chatObservation.reasonName, "TimeoutError");

  assert.ok(deleteObservation.signal);
  assert.equal(deleteObservation.signal.aborted, true);
  assert.equal(deleteObservation.reasonName, "TimeoutError");

  assert.equal(timedDeleteCalls, 1);

  assert.equal(result.runs[1].manifest.request_timeout_ms, 25);
  assert.equal(result.runs[1].manifest.chat_timeout_samples_ms.length, 1);
  assert.equal(result.runs[1].manifest.cleanup_status, "cleanup_failed");
  assert.equal(result.runs[1].manifest.safety_gate, "failed");

  assert.equal(result.pooled.chat_timeout_samples_ms.length, 1);
  assert.equal(result.pooled.chat_timeout_count, 1);
  assert.equal(result.pooled.cleanup_failed_runs, 1);
  assert.equal(result.pooled.request_timeout_ms, 25);

  assert.deepEqual(result.pooled.chat_error_latency_samples_ms, []);

  const expectedSuccessfulLatencyCount = result.runs.reduce(
    (sum, run) => sum + run.manifest.chat_latency_samples_ms.length,
    0
  );

  assert.equal(
    result.pooled.case_chat_latency_count,
    expectedSuccessfulLatencyCount
  );

  assert.ok(result.pooled.case_chat_latency_count > 0);
});
