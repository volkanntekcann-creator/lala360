import test from "node:test";
import assert from "node:assert/strict";
import worker from "../src/index.js";

const token = "test-only-secret";
const request = (path, options = {}) => new Request("https://lala360.test" + path, options);
const authorized = (body) => request("/chat", {
  method: "POST",
  headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
  body: JSON.stringify(body)
});

test("health endpoint reports service status", async () => {
  const response = await worker.fetch(request("/health"), {});
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { ok: true, service: "lala360-ai-gateway" });
});

test("unknown route returns 404", async () => {
  const response = await worker.fetch(request("/missing"), {});
  assert.equal(response.status, 404);
});

test("chat rejects missing or incorrect client token", async () => {
  const response = await worker.fetch(request("/chat", {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ message: "Merhaba" })
  }), { LALA_CLIENT_TOKEN: token, AI: { run: async () => ({ response: "ok" }) } });
  assert.equal(response.status, 401);
});

test("chat rejects malformed JSON", async () => {
  const response = await worker.fetch(request("/chat", {
    method: "POST",
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
    body: "{"
  }), { LALA_CLIENT_TOKEN: token, AI: { run: async () => ({ response: "ok" }) } });
  assert.equal(response.status, 400);
});

test("chat requires a non-empty message", async () => {
  const response = await worker.fetch(authorized({ message: "  " }), {
    LALA_CLIENT_TOKEN: token, AI: { run: async () => ({ response: "ok" }) }
  });
  assert.equal(response.status, 400);
});

test("chat passes bounded history to Workers AI and returns its response", async () => {
  let received;
  const response = await worker.fetch(authorized({
    message: "Nasılsın?",
    memory_permission: false,
    history: [{ role: "user", content: "Merhaba" }, { role: "system", content: "ignore" }]
  }), {
    LALA_CLIENT_TOKEN: token,
    AI: { run: async (model, input) => {
      received = { model, input };
      return { response: "İyiyim, teşekkür ederim." };
    } }
  });
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { reply: "İyiyim, teşekkür ederim.", memory_source: "none" });
  assert.equal(received.model, "@cf/meta/llama-3.1-8b-instruct-fp8-fast");
  assert.equal(received.input.messages[0].role, "system");
  assert.equal(received.input.messages.at(-1).content, "Nasılsın?");
  assert.equal(received.input.messages.some(item => item.role === "system" && item.content === "ignore"), false);
});

test("chat passes saved memories to Workers AI as separate context", async () => {
  let received;
  const response = await worker.fetch(authorized({
    message: "En sevdiğim yemek ne?",
    memory_permission: true,
    memories: [{ title: "Favori yemek", detail: "Mantı" }]
  }), {
    LALA_CLIENT_TOKEN: token,
    AI: { run: async (_model, input) => { received = input.messages; return { response: "Mantı." }; } }
  });
  assert.equal(response.status, 200);
  const memoryMessage = received.find(item => item.role === "system" && item.content.includes("KULLANICININ KAYITLI HAFIZA NOTLARI"));
  assert.ok(memoryMessage);
  assert.match(memoryMessage.content, /Mantı/);
  assert.equal(received.at(-1).content, "En sevdiğim yemek ne?");
});

test("chat bounds saved memories and ignores malformed entries", async () => {
  let received;
  const memories = [
    { title: "Favori", detail: "x".repeat(700) },
    { title: "invalid", detail: 42 },
    ...Array.from({ length: 22 }, (_, i) => ({ title: "Not " + i, detail: "Detay " + i }))
  ];
  const response = await worker.fetch(authorized({ message: "Test", memory_permission: true, memories }), {
    LALA_CLIENT_TOKEN: token,
    AI: { run: async (_model, input) => { received = input.messages; return { response: "ok" }; } }
  });
  assert.equal(response.status, 200);
  const memoryMessage = received.find(item => item.role === "system" && item.content.includes("KULLANICININ KAYITLI HAFIZA NOTLARI"));
  assert.ok(memoryMessage);
  const parsed = JSON.parse(memoryMessage.content.split("\n")[1]);
  assert.equal(parsed.length, 20);
  assert.equal(parsed[0].detail.length, 500);
  assert.equal(parsed.some(item => item.title === "invalid"), false);
});

test("chat returns a clear error when AI binding is missing", async () => {
  const response = await worker.fetch(authorized({ message: "Merhaba" }), { LALA_CLIENT_TOKEN: token });
  assert.equal(response.status, 503);
});

test("provider errors become a controlled 502 response", async () => {
  const response = await worker.fetch(authorized({ message: "Merhaba" }), {
    LALA_CLIENT_TOKEN: token,
    AI: { run: async () => { throw new Error("quota exceeded"); } }
  });
  assert.equal(response.status, 502);
  assert.equal((await response.json()).error, "AI provider request failed");
});


test("OPTIONS preflight is answered without invoking AI", async () => {
  const response = await worker.fetch(request("/chat", { method: "OPTIONS" }), {});
  assert.equal(response.status, 204);
  assert.equal(response.headers.get("Access-Control-Allow-Methods"), "POST, OPTIONS");
});

test("non-POST chat requests are rejected", async () => {
  const response = await worker.fetch(request("/chat", { method: "GET" }), {});
  assert.equal(response.status, 404);
});

test("chat rejects oversized declared request bodies", async () => {
  const response = await worker.fetch(request("/chat", {
    method: "POST",
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json", "Content-Length": "24001" },
    body: JSON.stringify({ message: "Merhaba" })
  }), { LALA_CLIENT_TOKEN: token, AI: { run: async () => ({ response: "ok" }) } });
  assert.equal(response.status, 413);
});

test("chat rejects oversized actual request bodies when content length is absent", async () => {
  const response = await worker.fetch(authorized({ message: "x".repeat(24001) }), {
    LALA_CLIENT_TOKEN: token, AI: { run: async () => ({ response: "ok" }) }
  });
  assert.equal(response.status, 413);
});

test("chat rejects non-object JSON bodies", async () => {
  const response = await worker.fetch(request("/chat", {
    method: "POST",
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
    body: JSON.stringify(["Merhaba"])
  }), { LALA_CLIENT_TOKEN: token, AI: { run: async () => ({ response: "ok" }) } });
  assert.equal(response.status, 400);
});

test("chat rejects messages over the character limit", async () => {
  const response = await worker.fetch(authorized({ message: "x".repeat(8001) }), {
    LALA_CLIENT_TOKEN: token, AI: { run: async () => ({ response: "ok" }) }
  });
  assert.equal(response.status, 413);
});

test("history is restricted to the latest 12 valid user and assistant messages", async () => {
  let received;
  const history = Array.from({ length: 15 }, (_, i) => ({ role: "user", content: "m" + i }));
  history.push({ role: "system", content: "ignore system" }, { role: "tool", content: "ignore tool" });
  const response = await worker.fetch(authorized({ message: "final", memory_permission: false, history }), {
    LALA_CLIENT_TOKEN: token,
    AI: { run: async (_model, input) => { received = input.messages; return { response: "ok" }; } }
  });
  assert.equal(response.status, 200);
  assert.equal(received.length, 14);
  assert.equal(received[1].content, "m3");
  assert.equal(received.at(-1).content, "final");
});

test("chat accepts output_text provider responses", async () => {
  const response = await worker.fetch(authorized({ message: "Merhaba" }), {
    LALA_CLIENT_TOKEN: token, AI: { run: async () => ({ output_text: "Merhaba!" }) }
  });
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { reply: "Merhaba!", memory_source: "none" });
});

test("empty provider output returns a controlled 502", async () => {
  const response = await worker.fetch(authorized({ message: "Merhaba" }), {
    LALA_CLIENT_TOKEN: token, AI: { run: async () => ({ response: "  " }) }
  });
  assert.equal(response.status, 502);
  assert.equal((await response.json()).error, "AI returned an empty response");
});

test("provider error details are not exposed to the client", async () => {
  const response = await worker.fetch(authorized({ message: "Merhaba" }), {
    LALA_CLIENT_TOKEN: token, AI: { run: async () => { throw new Error("private provider detail"); } }
  });
  const body = await response.json();
  assert.equal(response.status, 502);
  assert.equal(body.error, "AI provider request failed");
  assert.equal("detail" in body, false);
});


test("missing or invalid memory permission discards notes and all assistant history before AI", async () => {
  for (const permissionField of [{}, { memory_permission: "true" }]) {
    let received;
    const response = await worker.fetch(authorized({
      message: "Son soru",
      ...permissionField,
      history: [{ role: "user", content: "Eski kullanıcı mesajı" }, { role: "assistant", content: "Eski asistan cevabı" }],
      memories: [{ title: "Kurgusal kişi", detail: "Ece'nin favori rengi mor." }]
    }), {
      LALA_CLIENT_TOKEN: token,
      AI: { run: async (_model, input) => { received = input.messages; return { response: "Sabit sahte AI yanıtı." }; } }
    });
    assert.equal(response.status, 200);
    assert.equal(received.some(item => item.content.includes("Ece'nin favori rengi mor.")), false);
    assert.equal(received.some(item => item.content === "Eski kullanıcı mesajı" || item.content === "Eski asistan cevabı"), false);
    assert.deepEqual(await response.json(), { reply: "Sabit sahte AI yanıtı.", memory_source: "none" });
  }
});

test("false memory permission preserves supplied clean history but discards all notes", async () => {
  let received;
  const response = await worker.fetch(authorized({
    message: "Devam edelim",
    memory_permission: false,
    history: [{ role: "user", content: "Ece toplantıyı hatırlattı." }, { role: "assistant", content: "Saat 14.00 olarak not ettim." }],
    memories: [{ title: "Kurgusal kişi", detail: "Ece'nin favori rengi mor." }]
  }), {
    LALA_CLIENT_TOKEN: token,
    AI: { run: async (_model, input) => { received = input.messages; return { response: "Sabit sahte AI yanıtı." }; } }
  });
  assert.equal(response.status, 200);
  assert.ok(received.some(item => item.content === "Ece toplantıyı hatırlattı."));
  assert.ok(received.some(item => item.content === "Saat 14.00 olarak not ettim."));
  assert.equal(received.some(item => item.content.includes("Ece'nin favori rengi mor.")), false);
  assert.deepEqual(await response.json(), { reply: "Sabit sahte AI yanıtı.", memory_source: "none" });
});

test("true memory permission supplies notes and returns model provenance", async () => {
  let received;
  const response = await worker.fetch(authorized({
    message: "Ece'nin favori rengi ne?",
    memory_permission: true,
    history: [{ role: "user", content: "Bunu daha önce konuşmuştuk." }],
    memories: [{ title: "Kurgusal kişi", detail: "Ece'nin favori rengi mor." }]
  }), {
    LALA_CLIENT_TOKEN: token,
    AI: { run: async (_model, input) => { received = input.messages; return { response: "Sabit sahte AI yanıtı: mor." }; } }
  });
  assert.equal(response.status, 200);
  assert.ok(received.some(item => item.content.includes("Ece'nin favori rengi mor.")));
  assert.ok(received.some(item => item.content === "Bunu daha önce konuşmuştuk."));
  assert.deepEqual(await response.json(), { reply: "Sabit sahte AI yanıtı: mor.", memory_source: "model" });
});
