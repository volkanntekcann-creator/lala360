# Lala360 AI Gateway

This Cloudflare Worker is the server-side gateway for the Lala360 Android MVP. It uses the Cloudflare Workers AI binding; it does not call the OpenAI API.

## Required binding and secret

- Workers AI binding: `AI` (configured in `wrangler.toml`).
- Worker variable: `AI_MODEL` (defaults to `@cf/meta/llama-3.1-8b-instruct-fp8-fast`).
- Secret: `LALA_CLIENT_TOKEN`, a random private-test bearer token.

Never commit secrets to Git or send them in chat. The Android MVP currently stores the bearer token in app-local preferences. A token distributed in an APK can be extracted; this is suitable only for a controlled private test, not a public multi-user release.

## Deploy

From this directory, deploy with:

```sh
npx wrangler deploy --config wrangler.toml
npx wrangler secret put LALA_CLIENT_TOKEN --config wrangler.toml
```

Verify `GET /health`, then test `POST /chat` with a valid bearer token. The public health route does not prove that the AI binding or secret is configured; a successful authenticated chat request is required for end-to-end verification.

## Request

```http
POST /chat
Authorization: Bearer <LALA_CLIENT_TOKEN>
Content-Type: application/json
```

```json
{"message":"Merhaba Lala","history":[{"role":"user","content":"Önceki soru"},{"role":"assistant","content":"Önceki yanıt"}]}
```

Response: `{"reply":"..."}`.

The Worker accepts only user/assistant history entries, limits history to the latest 12 messages, validates request sizes, and does not expose provider error details to the client. The current token gate is not user authentication. Before public release, add per-user authentication, rate limiting/quotas, abuse monitoring, and a privacy policy.
