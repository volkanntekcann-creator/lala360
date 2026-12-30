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


## Authenticated D1 memory API (staging)

The existing Android MVP continues to use the legacy `POST /chat` route and its private-test bearer token. Because that shared token does not identify an account, the legacy route discards all client-supplied saved-memory notes; it may preserve only explicitly supplied chat history. The authenticated `/v1` API is additive until Android session migration is complete.

- `POST /v1/auth/challenge` and `POST /v1/auth/google`: Google ID-token challenge flow.
- `POST /v1/auth/refresh` and `POST /v1/auth/logout`: rotating refresh-token lifecycle.
- `GET|POST /v1/memories`, `PUT|DELETE /v1/memories/:id`: account-scoped D1 memory CRUD.
- `GET /v1/memory-cleanup`: list up to 25 failed vector-cleanup jobs for the authenticated account; returns identifiers and status metadata only, never memory content or vector IDs.
- `POST /v1/memory-cleanup/:memoryId/retry`: requeue one failed cleanup job owned by the authenticated account. The scheduled worker performs the retry; this endpoint does not call Vectorize directly.
- `DELETE /v1/memories/:id` returns `vector_cleanup: "completed"` only after Vectorize deletion and D1 sync cleanup both succeed; otherwise it returns `vector_cleanup: "pending"` while the tombstone prevents the memory from being retrieved. A repeated delete can also report the current cleanup status.
- Migration `0009_guard_memory_tombstone_cleanup.sql` prevents deletion of tombstones or unfinished cleanup queue rows until the corresponding Vectorize cleanup is completed. Account-wide deletion is not implemented by this API.
- The five-minute cleanup Cron is declared only in `wrangler.staging.toml`. Production `wrangler.toml` has no D1/Vectorize bindings, so this PR deliberately does not schedule a production cleanup consumer until the production runtime bindings are verified and explicitly configured.
- `POST /v1/chat`: JWT-authenticated chat with server-verified memory context and optional Vectorize retrieval. Memory context requires both an explicit request-level `memory_permission: true` and the user's server-side consent; a missing, disabled, or unreadable consent record blocks all D1/Vectorize memory context.
- `GET|PUT /v1/privacy/memory-consent`: authenticated, per-user consent. Missing records default to disabled; `PUT` accepts only the current consent version and appends a grant/revocation audit event.

Migration `0008_server_memory_consent.sql` is additive and idempotent. There is intentionally no automatic down migration: dropping these tables would erase consent/audit history and a code rollback that restores legacy memory transfer would bypass the server-authoritative policy. Roll back with a forward-fix Worker revision; do not drop consent tables as an operational rollback.

Session-authenticated data API requests (`/v1/chat`, `/v1/memories/*`, `/v1/memory-cleanup/*`, and `/v1/privacy/memory-consent`) share a per-user rate-limit key through the existing `AUTH_CHALLENGE_LIMITER` binding. With the current Wrangler simple limit, the threshold is 10 requests per 60 seconds per user. The login challenge continues to use a separate IP-prefixed key. If the limiter binding is missing or unavailable, these data API requests fail closed with HTTP 503; exceeded limits return HTTP 429. The Google sign-in, refresh, and logout endpoints are not covered by this per-user limiter and remain a separate hardening task.

When a cleanup job reaches its terminal `failed` state, the Worker emits a content-free `Lala360 vector cleanup reached terminal failed state` log event with a fixed error code. The log intentionally omits user IDs, memory IDs, vector IDs, and memory content. This is a signal for Cloudflare Workers Logs/Observability; it is not an automatic notification or guaranteed alert. Operators should periodically inspect the failed-job endpoint while the product has no alert delivery integration.

The staging Worker is configured in `wrangler.staging.toml` and targets the dedicated `lala360-memory-staging` D1 database and `lala360-memory-staging` Vectorize index. It is not the production Worker configuration.

Before any staging deployment, configure the `LALA_SESSION_SECRET` secret in the staging Worker. Never put that value in source control. Apply migrations only to the staging database after its contents and migration history have been independently verified.

The current Android client is not yet connected to the Google challenge/session flow or the `/v1` endpoints. Do not remove the legacy `/chat` route until a later Android release has implemented sign-in, token refresh, D1 memory synchronization, and a verified rollback path.
