const json = (value, status = 200) =>
  new Response(JSON.stringify(value), {
    status,
    headers: { "content-type": "application/json; charset=utf-8" }
  });

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, {
        status: 204,
        headers: {
          "Access-Control-Allow-Methods": "POST, OPTIONS",
          "Access-Control-Allow-Headers": "Content-Type, Authorization",
          "Access-Control-Max-Age": "86400"
        }
      });
    }

    const url = new URL(request.url);
    if (url.pathname === "/health" && request.method === "GET") {
      return json({ ok: true, service: "lala360-ai-gateway" });
    }
    if (url.pathname !== "/chat" || request.method !== "POST") {
      return json({ error: "Not found" }, 404);
    }
    if (!env.OPENAI_API_KEY) return json({ error: "AI service is not configured yet." }, 503);
    if (!env.LALA_CLIENT_TOKEN ||
        request.headers.get("Authorization") !== `Bearer ${env.LALA_CLIENT_TOKEN}`) {
      return json({ error: "Unauthorized" }, 401);
    }

    const length = Number(request.headers.get("content-length") || "0");
    if (length > 24000) return json({ error: "Request too large" }, 413);

    let body;
    try { body = await request.json(); }
    catch { return json({ error: "Invalid JSON" }, 400); }

    const message = typeof body.message === "string" ? body.message.trim() : "";
    const history = Array.isArray(body.history) ? body.history : [];
    if (!message) return json({ error: "Message is required" }, 400);
    if (message.length > 8000) return json({ error: "Message too long" }, 413);

    const input = [
      ...history.slice(-12).filter(item =>
        item && (item.role === "user" || item.role === "assistant") &&
        typeof item.content === "string"
      ).map(item => ({ role: item.role, content: item.content.slice(0, 4000) })),
      { role: "user", content: message }
    ];

    const upstream = await fetch("https://api.openai.com/v1/responses", {
      method: "POST",
      headers: {
        "Authorization": `Bearer ${env.OPENAI_API_KEY}`,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        model: env.OPENAI_MODEL || "gpt-6.3-astra",
        instructions: "Sen Lala360'sın. Türkçe konuş. Samimi, açık, doğru ve yardımcı ol. Bilmediğin şeyi uydurma.",
        input,
        max_output_tokens: 700
      })
    });

    const result = await upstream.json().catch(() => ({}));
    if (!upstream.ok) return json({ error: "AI provider request failed", provider_status: upstream.status }, 502);
    const answer = typeof result.output_text === "string" ? result.output_text.trim() : "";
    if (!answer) return json({ error: "AI returned an empty response" }, 502);
    return json({ reply: answer });
  }
};
