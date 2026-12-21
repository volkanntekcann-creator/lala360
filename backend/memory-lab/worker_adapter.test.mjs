import test from "node:test";
import assert from "node:assert/strict";
import { runWorkerEval } from "./worker_adapter.mjs";

const env = {
  LAB_WORKER_URL: "https://staging.example.workers.dev",
  LAB_BEARER_TOKEN: "test-token-not-real",
  LAB_COST_PER_CASE_USD: "0"
};
const dataset = {
  cases: [{
    id: "T01",
    query: "Toplantı hangi salonda?",
    history: ["Önce Salon A denmişti."],
    memory: [
      { id: "M-old", content: "Eski toplantı yeri Salon A.", active: false },
      { id: "M-new", content: "Güncel toplantı yeri Salon C.", active: true }
    ]
  }]
};

test("adapter sends only active synthetic context and records the Worker answer", async () => {
  let requestUrl;
  let requestBody;
  const traces = await runWorkerEval(dataset, {
    env,
    fetchImpl: async (url, options) => {
      requestUrl = String(url);
      requestBody = JSON.parse(options.body);
      assert.equal(options.headers.Authorization, "Bearer test-token-not-real");
      return new Response(JSON.stringify({ data: {
        reply: "Toplantı Salon C.",
        trace: {
          schema_version: 1,
          context_source: "client_supplied",
          context_memory_ids: ["M-new"],
          context_memory_count: 1,
          history_message_count: 1,
          retrieval_observed: false,
          action: null,
          action_observed: false
        }
      } }), { status: 200 });
    }
  });

  assert.equal(requestUrl, "https://staging.example.workers.dev/v1/chat");
  assert.deepEqual(requestBody.memories, [{ id: "M-new", title: "M-new", detail: "Güncel toplantı yeri Salon C." }]);
  assert.equal(requestBody.include_trace, true);
  assert.equal(requestBody.history.length, 1);
  assert.deepEqual(traces.T01.context_memory_ids, ["M-new"]);
  assert.deepEqual(traces.T01.retrieved_memory_ids, []);
  assert.equal(traces.T01.answer, "Toplantı Salon C.");
  assert.equal(traces.T01.action, null);
  assert.equal(traces.T01.action_observed, false);
  assert.equal(traces.T01.retrieval_observed, false);
  assert.equal(traces.T01.scoreable, false);
  assert.equal(traces.T01.cost_usd, 0);
});

test("adapter rejects missing credentials and invalid cost", async () => {
  await assert.rejects(
    () => runWorkerEval(dataset, { env: { ...env, LAB_BEARER_TOKEN: "" }, fetchImpl: async () => { throw new Error("must not call"); } }),
    /LAB_BEARER_TOKEN/
  );
  await assert.rejects(
    () => runWorkerEval(dataset, { env: { ...env, LAB_COST_PER_CASE_USD: "NaN" }, fetchImpl: async () => { throw new Error("must not call"); } }),
    /LAB_COST_PER_CASE_USD/
  );
});

test("adapter rejects a Worker response without the trace contract", async () => {
  await assert.rejects(
    () => runWorkerEval(dataset, {
      env,
      fetchImpl: async () => new Response(JSON.stringify({ data: { reply: "Yanıt." } }), { status: 200 })
    }),
    /trace sözleşmesi/
  );
});

test("adapter rejects non-HTTPS remote endpoints", async () => {
  await assert.rejects(
    () => runWorkerEval(dataset, { env: { ...env, LAB_WORKER_URL: "http://staging.example.workers.dev" } }),
    /HTTPS/
  );
});

test("adapter fails closed on Worker errors and malformed replies", async () => {
  await assert.rejects(
    () => runWorkerEval(dataset, {
      env,
      fetchImpl: async () => new Response(JSON.stringify({ error: { code: "AUTH_INVALID" } }), { status: 401 })
    }),
    /AUTH_INVALID/
  );
  await assert.rejects(
    () => runWorkerEval(dataset, {
      env,
      fetchImpl: async () => new Response("not-json", { status: 200 })
    }),
    /geçerli JSON/
  );
});
