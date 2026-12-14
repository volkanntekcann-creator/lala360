# Lala360 AI Gateway (prepared, not deployed)

This Cloudflare Worker is a server-side gateway for the OpenAI Responses API. It is separate from the Android APK so the OpenAI API key is never embedded in client code.

## Required server secrets

- OPENAI_API_KEY: an OpenAI project API key. API usage is billed separately from ChatGPT.
- LALA_CLIENT_TOKEN: a long random token used by this private-test gateway.

Do not commit either value to Git, put either value in Android resources, or send either value in screenshots or chat messages.

## Deploy

1. Create a Cloudflare account and install Wrangler on a computer or use Cloudflare's web dashboard.
2. From this directory, deploy the Worker with Wrangler.
3. Add both secrets using Wrangler secrets or the Cloudflare dashboard.
4. Test GET /health, then POST /chat with a valid bearer token.

The current bearer-token check is only a private prototype gate. A token shipped inside a distributed APK can be extracted. Before public release, replace this gate with per-user authentication, server-side quotas/rate limiting, abuse monitoring, and privacy controls. Do not distribute this gateway as a public service in its current form.

## Request

POST /chat
Authorization: Bearer <LALA_CLIENT_TOKEN>
Content-Type: application/json

{"message":"Merhaba Lala","history":[{"role":"user","content":"Önceki soru"},{"role":"assistant","content":"Önceki yanıt"}]}

Response: {"reply":"..."}

The Worker limits message size and forwards only the most recent 12 history entries. It does not currently send local memory notes to OpenAI.
