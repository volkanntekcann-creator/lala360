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
