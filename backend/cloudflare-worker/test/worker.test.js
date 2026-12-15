import test from "node:test";
import assert from "node:assert/strict";
import worker from "../src/index.js";

const token = "test-only-secret";

function fakeD1() {
  const rows = [];
  return { prepare(sql) {
    let values = [];
    return { bind(...args) { values=args; return this; },
      async all() { const owner=values[0]; return {results:rows.filter(r=>r.user_id===owner).sort((a,b)=>b.created_at.localeCompare(a.created_at)).slice(0,100).map(r=>({id:r.id,content:r.content,type:r.type,created_at:r.created_at,updated_at:r.updated_at}))}; },
      async first() { const [id,owner]=values; const r=rows.find(x=>x.id===id&&x.user_id===owner); return r?{id:r.id,content:r.content,type:r.type,created_at:r.created_at,updated_at:r.updated_at}:null; },
      async run() {
        if(sql.startsWith("INSERT")) { const [id,user_id,content,type,created_at,updated_at]=values; rows.push({id,user_id,content,type,created_at,updated_at}); return {meta:{changes:1}}; }
        if(sql.startsWith("UPDATE")) { const [content,type,updated_at,id,owner]=values; const r=rows.find(x=>x.id===id&&x.user_id===owner); if(!r)return {meta:{changes:0}}; Object.assign(r,{content,type,updated_at}); return {meta:{changes:1}}; }
        if(sql.startsWith("DELETE")) { const [id,owner]=values; const i=rows.findIndex(x=>x.id===id&&x.user_id===owner); if(i<0)return {meta:{changes:0}}; rows.splice(i,1); return {meta:{changes:1}}; }
        throw new Error("Unexpected SQL");
      }
    };
  }};
}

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
    history: [{ role: "user", content: "Merhaba" }, { role: "system", content: "ignore" }]
  }), {
    LALA_CLIENT_TOKEN: token,
    AI: { run: async (model, input) => {
      received = { model, input };
      return { response: "İyiyim, teşekkür ederim." };
    } }
  });
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { reply: "İyiyim, teşekkür ederim." });
  assert.equal(received.model, "@cf/meta/llama-3.1-8b-instruct-fp8-fast");
  assert.equal(received.input.messages[0].role, "system");
  assert.equal(received.input.messages.at(-1).content, "Nasılsın?");
  assert.equal(received.input.messages.some(item => item.role === "system" && item.content === "ignore"), false);
});

test("chat passes saved memories to Workers AI as separate context", async () => {
  let received;
  const response = await worker.fetch(authorized({
    message: "En sevdiğim yemek ne?",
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
  const response = await worker.fetch(authorized({ message: "Test", memories }), {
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
  assert.equal(response.headers.get("Access-Control-Allow-Methods"), "GET, POST, PUT, DELETE, OPTIONS");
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
  const response = await worker.fetch(authorized({ message: "final", history }), {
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
  assert.deepEqual(await response.json(), { reply: "Merhaba!" });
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

test("D1 memory API supports authenticated CRUD", async () => {
  const DB=fakeD1(), headers={Authorization:`Bearer ${token}`,"Content-Type":"application/json"};
  const env={LALA_CLIENT_TOKEN:token,LALA_MEMORY_USER_ID:"volkan",DB};
  const createdRes=await worker.fetch(request("/memories",{method:"POST",headers,body:JSON.stringify({content:'{"title":"Favori yemek","detail":"Mantı"}',type:"manual"})}),env);
  assert.equal(createdRes.status,201);
  const created=await createdRes.json();
  assert.ok(created.id); assert.equal(created.content,'{"title":"Favori yemek","detail":"Mantı"}');
  const listed=await worker.fetch(request("/memories",{headers}),env);
  assert.equal((await listed.json()).length,1);
  const updated=await worker.fetch(request("/memories/"+created.id,{method:"PUT",headers,body:JSON.stringify({content:"Güncel not"})}),env);
  assert.equal(updated.status,200); assert.equal((await updated.json()).content,"Güncel not");
  const deleted=await worker.fetch(request("/memories/"+created.id,{method:"DELETE",headers}),env);
  assert.equal(deleted.status,204);
  assert.deepEqual(await (await worker.fetch(request("/memories",{headers}),env)).json(),[]);
});
test("D1 memory API enforces auth and reports missing binding", async () => {
  const unauthorized=await worker.fetch(request("/memories"),{LALA_CLIENT_TOKEN:token,DB:fakeD1()});
  assert.equal(unauthorized.status,401);
  const missing=await worker.fetch(request("/memories",{headers:{Authorization:`Bearer ${token}`}}),{LALA_CLIENT_TOKEN:token});
  assert.equal(missing.status,503);
});
test("D1 memory API rejects invalid memory content", async () => {
  const headers={Authorization:`Bearer ${token}`,"Content-Type":"application/json"};
  const response=await worker.fetch(request("/memories",{method:"POST",headers,body:JSON.stringify({content:" "})}),{LALA_CLIENT_TOKEN:token,DB:fakeD1()});
  assert.equal(response.status,400);
});

test("D1 memory records are isolated by configured user id", async () => {
  const DB=fakeD1(), headers={Authorization:`Bearer ${token}`,"Content-Type":"application/json"};
  const ownerEnv={LALA_CLIENT_TOKEN:token,LALA_MEMORY_USER_ID:"owner",DB};
  const otherEnv={LALA_CLIENT_TOKEN:token,LALA_MEMORY_USER_ID:"other",DB};
  const created=await worker.fetch(request("/memories",{method:"POST",headers,body:JSON.stringify({content:"private"})}),ownerEnv);
  assert.equal(created.status,201);
  const otherList=await worker.fetch(request("/memories",{headers}),otherEnv);
  assert.deepEqual(await otherList.json(),[]);
});
