# Lala360 Worker API v1: authentication and response contract

This document describes the private test API implemented on the PR branch. It is not a deployment instruction.

## Authentication

All `/v1/chat` and `/v1/memories` requests require:

`Authorization: Bearer <JWT>`

The Worker accepts only HS256-signed JWTs. It verifies the signature with the server-only `LALA_SESSION_SECRET` (minimum 32 characters), then validates:

- `sub`: non-empty authenticated user identifier
- `iat`: required numeric issue time (no more than 60 seconds in the future)
- `exp`: required numeric expiration in the future; token lifetime may not exceed 24 hours
- `nbf`: checked when present
- `iss`: required exact match for `LALA_SESSION_ISSUER`
- `aud`: required exact match or containing value for `LALA_SESSION_AUDIENCE`

The verified `sub` is the sole D1 `user_id`. The Worker never reads an identity from a request body, query string, or user-controlled header. All memory SELECT, INSERT, UPDATE, and DELETE statements bind that verified identity. A record owned by another subject is indistinguishable from a missing record.

The signing secret must be configured as a Cloudflare Worker secret, never committed to Git:

```sh
npx wrangler secret put LALA_SESSION_SECRET
```

The issuer and audience are non-secret configuration values in `wrangler.toml`. Do not use a shared static API key as a user identity. A trusted authentication/issuance service must create signed, short-lived session tokens. This repository change verifies tokens; it does not implement a public login or token-issuance service.

## Endpoints

- `POST /v1/chat`
- `GET /v1/memories`
- `POST /v1/memories`
- `PUT /v1/memories/{id}`
- `DELETE /v1/memories/{id}`

Legacy unversioned `/chat` and `/memories` routes are not part of this contract.

## Response envelope

Successful responses use:

```json
{
  "data": {},
  "request_id": "server-generated-uuid"
}
```

Errors use the same stable shape for chat and memory endpoints:

```json
{
  "error": {
    "code": "AUTH_INVALID",
    "message": "Oturum geçersiz veya süresi dolmuş.",
    "request_id": "server-generated-uuid"
  }
}
```

Do not expose provider details, secrets, SQL errors, or stack traces in client-facing messages. The request ID is safe to include in diagnostic reports.

## D1 ownership invariant

Every query touching `memories` must include the authenticated `userId` as a bound SQL parameter. Never interpolate identity into SQL and never trust a client-provided `user_id`.

## Test boundary

The tests create short-lived test JWTs using a test-only secret in Node's test process. They do not need or use the production Cloudflare secret. CI tests do not deploy the Worker or modify the production D1 database.
