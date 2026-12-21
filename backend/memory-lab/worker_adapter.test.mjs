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

test("adapter seeds synthetic D1 memories, sends IDs only, records trace v2, and cleans up", async () => {
  const calls = [];
  const traces = await runWorkerEval(dataset, {
    env,
    fetchImpl: async (url, options) => {
      const parsedUrl = new URL(url);
      const body = options.body ? JSON.parse(options.body) : null;
      calls.push({ url: parsedUrl.toString(), method: options.method, body });
      assert.equal(options.headers.Authorization, "Bearer test-token-not-real");

      if (parsedUrl.pathname === "/v1/memories" && options.method === "POST") {
        return new Response(JSON.stringify({ data: {
          id: body.id,
          content: body.content
        } }), { status: 201 });
      }
      if (parsedUrl.pathname === "/v1/chat" && options.method === "POST") {
        const serverId = body.memory_ids[0];
        assert.match(serverId, /^lab_[a-f0-9]{32}$/);
        assert.equal("memories" in body, false);
        return new Response(JSON.stringify({ data: {
          reply: "Toplantı Salon C.",
          trace: {
            schema_version: 2,
            context_source: "server_retrieval",
            context_memory_ids: [serverId],
            context_memory_count: 1,
            history_message_count: 1,
            retrieval_observed: true,
            retrieval_strategy: "dense_vector",
            retrieval_model: "@cf/baai/bge-m3",
            retrieved_memory_ids: [serverId],
            retrieval_scores: [{ id: serverId, score: 0.92 }],
            retrieval_status: "ok",
            action: null,
            action_observed: false
          }
        } }), { status: 200 });
      }
      if (parsedUrl.pathname.startsWith("/v1/memories/lab_") && options.method === "DELETE") {
        return new Response(JSON.stringify({ data: { deleted: true } }), { status: 200 });
      }
      throw new Error("Unexpected request " + options.method + " " + parsedUrl.pathname);
    }
  });

  const chat = calls.find(call => call.url.endsWith("/v1/chat"));
  const create = calls.find(call => call.method === "POST" && call.url.endsWith("/v1/memories"));
  const cleanup = calls.find(call => call.method === "DELETE");
  assert.deepEqual(JSON.parse(create.body.content), { title: "M-new", detail: "Güncel toplantı yeri Salon C." });
  assert.equal(chat.body.memory_ids.length, 1);
  assert.equal("memories" in chat.body, false);
  assert.ok(cleanup);
  assert.deepEqual(traces.T01.context_memory_ids, ["M-new"]);
  assert.deepEqual(traces.T01.retrieved_memory_ids, ["M-new"]);
  assert.equal(traces.T01.answer, "Toplantı Salon C.");
  assert.equal(traces.T01.action, null);
  assert.equal(traces.T01.action_observed, false);
  assert.equal(traces.T01.retrieval_observed, true);
  assert.equal(traces.T01.scoreable, false);
  assert.equal(traces.T01.cost_usd, 0);
});

test("adapter records D1-verified fallback without claiming semantic retrieval", async () => {
  const traces = await runWorkerEval(dataset, {
    env,
    fetchImpl: async (url, options) => {
      const parsedUrl = new URL(url);
      const body = options.body ? JSON.parse(options.body) : null;
      if (parsedUrl.pathname === "/v1/memories" && options.method === "POST") {
        return new Response(JSON.stringify({ data: { id: body.id } }), { status: 201 });
      }
      if (parsedUrl.pathname === "/v1/chat") {
        return new Response(JSON.stringify({ data: {
          reply: "Toplantı Salon C.",
          trace: {
            schema_version: 2,
            context_source: "server_verified",
            context_memory_ids: body.memory_ids,
            context_memory_count: 1,
            history_message_count: 1,
            retrieval_observed: false,
            retrieval_strategy: "none",
            retrieval_model: null,
            retrieved_memory_ids: [],
            retrieval_status: "not_configured",
            action: null,
            action_observed: false
          }
        } }), { status: 200 });
      }
      return new Response(JSON.stringify({ data: { deleted: true } }), { status: 200 });
    }
  });
  assert.equal(traces.T01.context_source, "server_verified");
  assert.equal(traces.T01.retrieval_observed, false);
  assert.deepEqual(traces.T01.retrieved_memory_ids, []);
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

test("adapter rejects a Worker response without the trace v2 contract", async () => {
  await assert.rejects(
    () => runWorkerEval(dataset, {
      env,
      fetchImpl: async (url, options) => {
        const pathname = new URL(url).pathname;
        if (pathname === "/v1/memories" && options.method === "POST") {
          return new Response(JSON.stringify({ data: { id: JSON.parse(options.body).id } }), { status: 201 });
        }
        if (pathname === "/v1/chat") {
          return new Response(JSON.stringify({ data: { reply: "Yanıt." } }), { status: 200 });
        }
        return new Response(JSON.stringify({ data: { deleted: true } }), { status: 200 });
      }
    }),
    /trace v2/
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
      fetchImpl: async (url, options) => {
        const pathname = new URL(url).pathname;
        if (pathname === "/v1/memories" && options.method === "POST") {
          return new Response(JSON.stringify({ data: { id: JSON.parse(options.body).id } }), { status: 201 });
        }
        if (pathname === "/v1/chat") {
          return new Response(JSON.stringify({ error: { code: "AUTH_INVALID" } }), { status: 401 });
        }
        return new Response(JSON.stringify({ data: { deleted: true } }), { status: 200 });
      }
    }),
    /AUTH_INVALID/
  );
  await assert.rejects(
    () => runWorkerEval(dataset, {
      env,
      fetchImpl: async (url, options) => {
        const pathname = new URL(url).pathname;
        if (pathname === "/v1/memories" && options.method === "POST") {
          return new Response(JSON.stringify({ data: { id: JSON.parse(options.body).id } }), { status: 201 });
        }
        if (pathname === "/v1/chat") return new Response("not-json", { status: 200 });
        return new Response(JSON.stringify({ data: { deleted: true } }), { status: 200 });
      }
    }),
    /geçerli JSON/
  );
});




test("adapter never deletes an existing memory when synthetic ID creation conflicts", async () => {
  let deleteCalls = 0;
  await assert.rejects(
    () => runWorkerEval(dataset, {
      env,
      fetchImpl: async (url, options) => {
        const pathname = new URL(url).pathname;
        if (pathname === "/v1/memories" && options.method === "POST") {
          return new Response(JSON.stringify({ error: { code: "MEMORY_ALREADY_EXISTS" } }), { status: 409 });
        }
        if (options.method === "DELETE") deleteCalls++;
        return new Response(JSON.stringify({ data: { deleted: true } }), { status: 200 });
      }
    }),
    /MEMORY_ALREADY_EXISTS/
  );
  assert.equal(deleteCalls, 0);
});
