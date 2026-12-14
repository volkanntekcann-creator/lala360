const json = (value, status = 200, extraHeaders = {}) =>
  new Response(JSON.stringify(value), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      ...extraHeaders
    }
  });

const corsHeaders = {
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Authorization",
  "Access-Control-Max-Age": "86400"
};

const MODEL = "@cf/meta/llama-3.1-8b-instruct-fp8-fast";
const SYSTEM_PROMPT = "Sen Lala360'sın. Türkçe konuş. Samimi, açık, doğru ve yardımcı ol. Bilmediğin şeyi uydurma; emin olmadığında bunu açıkça söyle.";

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders });
    }

    const url = new URL(request.url);
    if (url.pathname === "/health" && request.method === "GET") {
      return json({ ok: true, service: "lala360-ai-gateway" });
    }
    if (url.pathname !== "/chat" || request.method !== "POST") {
      return json({ error: "Not found" }, 404);
    }

    if (!env.LALA_CLIENT_TOKEN ||
        request.headers.get("Authorization") !== `Bearer ${env.LALA_CLIENT_TOKEN}`) {
      return json({ error: "Unauthorized" }, 401);
    }
    if (!env.AI || typeof env.AI.run !== "function") {
      return json({ error: "Workers AI binding is not configured." }, 503);
    }

    const declaredLength = Number(request.headers.get("content-length") || "0");
    if (declaredLength > 24000) return json({ error: "Request too large" }, 413);

    let body;
    try { body = await request.json(); }
    catch { return json({ error: "Invalid JSON" }, 400); }

    const message = typeof body.message === "string" ? body.message.trim() : "";
    if (!message) return json({ error: "Message is required" }, 400);
    if (message.length > 8000) return json({ error: "Message too long" }, 413);

    const history = Array.isArray(body.history) ? body.history : [];
    const messages = [
      { role: "system", content: SYSTEM_PROMPT },
      ...history.slice(-12).filter(item =>
        item && (item.role === "user" || item.role === "assistant") &&
        typeof item.content === "string"
      ).map(item => ({ role: item.role, content: item.content.slice(0, 4000) })),
      { role: "user", content: message }
    ];

    try {
      const result = await env.AI.run(env.AI_MODEL || MODEL, {
        messages,
        max_tokens: 700
      });
      const reply = typeof result?.response === "string"
        ? result.response.trim()
        : typeof result?.output_text === "string"
          ? result.output_text.trim()
          : "";
      if (!reply) return json({ error: "AI returned an empty response" }, 502);
      return json({ reply });
    } catch (error) {
      return json({
        error: "AI provider request failed",
        detail: String(error?.message || "Unknown provider error").slice(0, 300)
      }, 502);
    }
  }
};
