# Lala360 AI Gateway + Persistent Memory

Cloudflare Worker provides the Lala360 AI gateway and a D1-backed memory API. The PR branch implements a versioned API with server-verified JWT identity. This configuration is for controlled testing only and has not been deployed.

## Resource separation

| Component | Working directory | Wrangler config | Worker name |
|---|---|---|---|
| Existing/production API config | `backend/cloudflare-worker` | `wrangler.toml` | `lala360` |
| Staging API | `backend/cloudflare-worker` | `wrangler.staging.toml` | `lala360-staging` |
| Staging token issuer | `backend/cloudflare-worker/token-issuer` | `wrangler.staging.toml` | `lala360-staging-token-issuer` |

The token issuer intentionally has no default `wrangler.toml`. Its only checked-in Wrangler config is the staging-specific file. Always run commands from the component's working directory and pass its config explicitly. Never use a bare `wrangler deploy`, `wrangler dev`, or `wrangler preview` as a staging command: Wrangler may select a default config or a different execution mode. In particular, `wrangler preview` is not the staging deployment command.

## Staging deployment guardrails

The staging API config binds only to the dedicated D1 database named `lala360-memory-staging`. Static CI validates the database name and configuration shape; deployment validation requires a valid Cloudflare D1 identifier and a configured Google Web Client ID. The manually gated staging rollout workflow additionally pins the expected staging D1 identifier before applying migrations.

Run the following only after the separate staging resources have been explicitly approved and provisioned:

```bash
cd backend/cloudflare-worker
npm run validate:staging:static
npm run validate:staging:deploy
npm run deploy:staging
npm run deploy:staging:issuer
```

The deployment scripts always pass the component-specific `--config` path. The API script selects only `wrangler.staging.toml`; the issuer script runs from `token-issuer/` and selects that directory's own `wrangler.staging.toml`. Both scripts first validate the API and issuer names, entrypoints, D1 identity, and rate-limit binding. The issuer configuration is checked to ensure it does not bind the API D1 database.

The static check is safe for CI and does not contact Cloudflare. The deploy check is a local preflight only; it does not create resources, configure secrets, deploy, or guarantee that Cloudflare account resources/secrets exist. Do not run deployment scripts until there is a separate explicit approval for Cloudflare-side changes.

## Cloudflare resources and secrets

- Staging API: Workers AI binding `AI`; D1 binding `DB` to `lala360-memory-staging`.
- Staging API variables: `AI_MODEL`, `LALA_SESSION_ISSUER`, and `LALA_SESSION_AUDIENCE`.
- Staging API secret: `LALA_SESSION_SECRET` (at least 32 characters; never commit it).
- Staging issuer: separate Worker, separate rate-limit binding, no D1 binding.
- Staging issuer secrets: `ADMIN_TOKEN` and the same `LALA_SESSION_SECRET` used by the staging API.
- Both Workers must use `iss=lala360` and `aud=lala360-api`.

Provisioning D1, applying migrations, creating Workers, setting secrets, configuring Cloudflare Access, and deploying are separate operations. None are performed by CI or by these validation scripts. The current production Cloudflare service and its settings are outside this PR's deployment workflow.

## API v1

Every endpoint requires `Authorization: Bearer <JWT>`. The Worker verifies an HS256 signature and the `sub`, `iat`, `exp`, `iss`, and `aud` claims. Tokens must expire within 24 hours. The JWT signing secret is stored only as a Worker secret.

The verified JWT `sub` is the only source of the D1 `user_id`. Client-supplied `user_id` values in JSON, query parameters, or headers are never used for ownership or authorization.

Endpoints:

- `POST /v1/chat`
- `GET /v1/memories`
- `POST /v1/memories` with JSON `{"content":"...","type":"manual"}`
- `PUT /v1/memories/{id}` with JSON `{"content":"...","type":"manual"}`
- `DELETE /v1/memories/{id}`

Successful responses use `{"data":...,"request_id":"..." }`; errors use `{"error":{"code":"...","message":"...","request_id":"..."}}`.

The Android PR test client stores the JWT session token in its local app preferences and calls the versioned endpoints. Do not distribute this test build publicly. A production release requires a trusted authentication/token-issuance service, rate limits and quotas, abuse monitoring, secure token storage/refresh, and a privacy policy. This PR implements token verification, not a public login or token-issuance service.

D1 is never exposed directly to the Android client. All D1 queries are scoped to the verified subject.

The Android client sends at most 20 `memory_ids`, never memory text. The Worker resolves those IDs against the verified JWT subject and excludes entries in the permanent `memory_deletions` ledger. When the staging Vectorize binding is healthy, server-side semantic retrieval supersedes the client-selected IDs; when it is unavailable, only the D1-verified ID context is used. Arbitrary client-supplied `memories` text is ignored.

## Staging JWT issuer

The separate token-issuer Worker is under `token-issuer/`. Its staging config is `token-issuer/wrangler.staging.toml`; the API verifier config is `wrangler.staging.toml`.

- Endpoint: `POST /issue`
- Allowed subjects: exactly `user-a` and `user-b`; the JSON request body is the only accepted identity source.
- Default token lifetime: 900 seconds. Optional `ttlSeconds` must be a positive safe integer no greater than 86400.
- Required controls: server-side `ADMIN_TOKEN`, server-side `LALA_SESSION_SECRET`, and an IP-keyed Cloudflare rate-limit binding (10 requests per 60 seconds). Missing rate limiting fails closed.
- The issuer has no CORS allowance and accepts no query-string subject.

Apply a Cloudflare Access policy in front of the issuer hostname as an additional administrative boundary. The issuer returns only a signed session token and its metadata; it never returns the HMAC secret. Neither secret belongs in Android, source control, build logs, or client-side configuration.

Cloudflare's Worker Rate Limiting binding is approximate and per-location, not a strict global quota. Keep the high-entropy `ADMIN_TOKEN` and Cloudflare Access policy as primary access controls; do not treat rate limiting as a substitute for authentication.

## Verification status

Node unit tests and static configuration checks run in CI. They do not constitute live token issuance, Cloudflare rate-limit, D1 CRUD/persistence, or Android end-to-end verification. The staging Worker services and D1 resource have not been provisioned or deployed.


## Google session issuance (staging)

The API Worker exposes Google challenge-based sign-in and refresh endpoints:

- `POST /v1/auth/challenge`
- `POST /v1/auth/google`
- `POST /v1/auth/refresh`
- `POST /v1/auth/logout`

The Worker verifies the Google ID token signature against Google's published JWKS, then checks issuer, audience, nonce, expiry and issue time. Login challenges are single-use. Refresh tokens are stored only as SHA-256 hashes. Rotation updates the old token and inserts its replacement in one transactional D1 batch, so a failed insert cannot leave the session half-rotated; detected reuse revokes the token family.

Before a staging deployment, replace `REPLACE_WITH_GOOGLE_WEB_CLIENT_ID` in `wrangler.staging.toml` with the OAuth **Web application** client ID from Google Cloud Console. This identifier is public configuration, not a secret. The Android build must use the same Web Client ID through the Gradle property `GOOGLE_WEB_CLIENT_ID` (for example, `-PGOOGLE_WEB_CLIENT_ID=<client-id>`). The deployment validator intentionally blocks deployment while the placeholder remains.

The API also requires the already-provisioned staging D1 auth tables (`auth_login_challenges` and `auth_refresh_tokens`) and the existing server-only `LALA_SESSION_SECRET`. This PR adds the retrieval sync migration `0005_create_memory_vector_sync.sql`; it does not apply it or execute any Cloudflare-side migration.

## Server-side semantic memory retrieval (staging)

The chat Worker can use a tenant-scoped Vectorize index for server-side semantic retrieval. D1 remains the source of truth; Vectorize stores only embeddings keyed by a tenant-scoped opaque vector ID; the D1 memory ID is carried as non-filtered metadata. Every candidate returned by Vectorize is re-read from D1 with the authenticated JWT subject before it can enter the model context.

The staging binding is `MEMORY_INDEX` and expects a Vectorize index named `lala360-memory-staging`. Before any staging deployment, provision the index and its metadata filter:

```bash
cd backend/cloudflare-worker
npx wrangler vectorize create lala360-memory-staging --dimensions=1024 --metric=cosine
npx wrangler vectorize create-metadata-index lala360-memory-staging --property-name=user_key --type=string
```

The 1024-dimensional configuration follows the BAAI BGE-M3 model specification. The Worker derives a tenant key using HMAC-SHA-256 with the server-only session secret and stores only that 64-character digest as the indexed `user_key` metadata. Do not replace this with a raw user ID. Vectorize metadata filtering is applied before nearest-neighbor selection; the Worker still performs a second ownership check against D1.

Migration `0005_create_memory_vector_sync.sql` records which D1 memory content hash and embedding model have been indexed. The first chat after enabling the binding lazily indexes up to 500 memories for that user, in batches. New or edited memory content is detected by its hash on the next chat. Deletion attempts to remove the corresponding vector; if that asynchronous cleanup fails, the D1 ownership lookup prevents the stale vector from entering context.

Retrieval trace schema v2 distinguishes server retrieval from legacy Android-supplied context. `retrieval_observed=true` means the vector query ran; `retrieved_memory_ids` contains only IDs that were also verified in D1 for the authenticated user. Retrieval errors do not get reported as successful searches. If the Vectorize binding is absent or unhealthy, the Worker retains the existing client-context compatibility path.

Provisioning the Vectorize index, applying D1 migration 0004, setting secrets, deploying Workers, and changing production resources are separate Cloudflare-side operations. CI does not perform them. Production `wrangler.toml` is intentionally unchanged by this feature branch.
