# Lala360 AI Gateway + Persistent Memory

Cloudflare Worker provides the Lala360 AI gateway and a D1-backed memory API. The PR branch implements a versioned API with server-verified JWT identity. This configuration is for controlled testing only and has not been deployed.

## Cloudflare resources

- Workers AI binding: `AI`.
- D1 binding: `DB`, database name `lala360-memory`.
- Worker variables: `AI_MODEL`, `LALA_SESSION_ISSUER`, and `LALA_SESSION_AUDIENCE`.
- Worker secret: `LALA_SESSION_SECRET` (at least 32 characters; never commit it).

The D1 database ID remains a placeholder in this PR. Provisioning D1, applying migrations, setting secrets, and deploying are separate operations and are intentionally not performed as part of this code change.

When a dedicated staging environment is approved and ready, its setup will include:

```bash
npx wrangler d1 create lala360-memory
npx wrangler d1 migrations apply lala360-memory --remote --config wrangler.toml
npx wrangler secret put LALA_SESSION_SECRET --config wrangler.toml
```

Do not run deployment commands against the production Worker as part of PR validation.

## API v1

Every endpoint requires `Authorization: Bearer <JWT>`. The Worker verifies an HS256 signature and the `sub`, `iat`, `exp`, `iss`, and `aud` claims. Tokens must expire within 24 hours. The JWT signing secret is stored only as a Worker secret.

The verified JWT `sub` is the only source of the D1 `user_id`. Client-supplied `user_id` values in JSON, query parameters, or headers are never used for ownership or authorization.

Endpoints:

- `POST /v1/chat`
- `GET /v1/memories`
- `POST /v1/memories` with JSON `{"content":"...","type":"manual"}`
- `PUT /v1/memories/{id}` with JSON `{"content":"...","type":"manual"}`
- `DELETE /v1/memories/{id}`

Successful responses use `{"data":...,"request_id":"..."}`. Errors use `{"error":{"code":"...","message":"...","request_id":"..."}}`.

The Android PR test client stores the JWT session token in its local app preferences and calls the versioned endpoints. Do not distribute this test build publicly. A production release requires a trusted authentication/token-issuance service, rate limits and quotas, abuse monitoring, secure token storage/refresh, and a privacy policy. This PR implements token verification, not a public login or token-issuance service.

D1 is never exposed directly to the Android client. All D1 queries are scoped to the verified subject.


## Isolated staging JWT issuer

The PR also contains a separate token-issuer Worker under `token-issuer/`. It is not part of the AI gateway Worker and has its own Wrangler configuration:

- Issuer config: `token-issuer/wrangler.staging.toml`
- Staging verifier config: `wrangler.staging.toml`
- Issuer endpoint: `POST /issue`
- Allowed subjects: exactly `user-a` and `user-b`; the JSON request body is the only accepted identity source.
- Default token lifetime: 900 seconds. Optional `ttlSeconds` must be a positive safe integer no greater than 86400.
- Issuer and audience: `lala360` and `lala360-api`, exactly matching the staging verifier configuration.
- Required controls: server-side `ADMIN_TOKEN`, server-side `LALA_SESSION_SECRET`, and a mandatory IP-keyed Cloudflare rate-limit binding (10 requests per 60 seconds). Missing rate limiting fails closed.

The issuer returns only a signed session token and its metadata. It never returns the HMAC secret. Neither secret belongs in Android, source control, build logs, or client-side configuration. The issuer intentionally has no CORS allowance and accepts no query-string subject.

Before any staging deployment, provision a separate staging D1 database and configure the same randomly generated `LALA_SESSION_SECRET` in both staging Workers. Configure `ADMIN_TOKEN` only on the issuer. Apply a Cloudflare Access policy in front of the issuer hostname as an additional administrative boundary. Use the staging config files explicitly; do not use the production Worker configuration.

Example secret setup (commands are documentation only; they have not been run):

```sh
npx wrangler secret put LALA_SESSION_SECRET --config wrangler.staging.toml
npx wrangler secret put LALA_SESSION_SECRET --config token-issuer/wrangler.staging.toml
npx wrangler secret put ADMIN_TOKEN --config token-issuer/wrangler.staging.toml
```

The staging token issuer and staging verifier have not been deployed. Unit tests do not constitute live token-issuance, Cloudflare rate-limit, D1, or Android end-to-end verification.

Cloudflare's Worker Rate Limiting binding is an approximate, per-location limit; it is not a strict global quota and a burst may exceed the configured threshold while counters synchronize. The issuer uses the connecting IP as its key because it is an admin-only endpoint. Keep the high-entropy `ADMIN_TOKEN` and Cloudflare Access policy as the primary access controls; do not treat this rate limit as a substitute for authentication. The namespace ID is isolated for this issuer and must remain unique within the Cloudflare account.
