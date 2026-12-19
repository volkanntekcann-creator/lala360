# Lala360 Staging Deployment Runbook

This runbook provisions an isolated staging environment. It must never point to the production Worker, production D1 database, or production secrets.

## Current state

- Staging resources have not been created.
- Migrations `0001_create_memories.sql` and `0002_create_auth_sessions.sql` are source files only; neither has been applied.
- The current `wrangler.toml` defines only the default Worker. It does not yet define `env.staging`.
- Do not deploy until the staging D1 binding and every staging secret below are configured and verified.
- This runbook is preparation only; it does not authorize a production change.

## Required isolated resources

| Resource | Staging value |
|---|---|
| Worker | `lala360-staging` |
| D1 database | `lala360-staging` |
| D1 binding | `DB` |
| Workers AI binding | `AI` |
| Session issuer | `lala360-staging` |
| Session audience | `lala360-android-staging` |

The D1 database ID is assigned by Cloudflare when the staging database is created. It must be copied from that creation response into the staging-only Wrangler configuration. Never reuse the production database ID.

## Wrangler staging configuration

Add the following environment-specific configuration to `backend/cloudflare-worker/wrangler.toml`. Replace the D1 ID placeholder with the ID returned by Cloudflare. Do not commit secret values.

```toml
[env.staging]
name = "lala360-staging"

[env.staging.ai]
binding = "AI"

[env.staging.vars]
AI_MODEL = "@cf/meta/llama-3.1-8b-instruct-fp8-fast"
GOOGLE_WEB_CLIENT_ID = "<staging Google Web OAuth client ID>"
LALA_SESSION_ISSUER = "lala360-staging"
LALA_SESSION_AUDIENCE = "lala360-android-staging"

[[env.staging.d1_databases]]
binding = "DB"
database_name = "lala360-staging"
database_id = "<staging D1 database ID>"
migrations_dir = "migrations"
```

Wrangler environment bindings and variables must be explicitly defined for staging; do not assume that the default environment's bindings or variables are inherited.

## Provisioning sequence

Run these only while authenticated to the intended Cloudflare account and after verifying the account and project:

1. Create the isolated D1 database: `npx wrangler d1 create lala360-staging`.
2. Add the returned database ID to the `env.staging` configuration above and review the diff.
3. Set the four Worker secrets in the staging environment:
   - `npx wrangler secret put LALA_CLIENT_TOKEN --env staging`
   - `npx wrangler secret put LALA_SESSION_SECRET --env staging`
   - `npx wrangler secret put GOOGLE_WEB_CLIENT_ID --env staging` only if it is not supplied as a non-secret staging variable; choose one source, not two.
4. Confirm the Google Web OAuth client ID is the staging client ID and its authorized Android package/signing certificate match the staging test build.
5. Apply the two forward migrations to staging only:
   - `npx wrangler d1 migrations apply lala360-staging --remote --env staging`
6. Verify the migration list and table schema against both SQL files before deploying.
7. Deploy only the staging Worker: `npx wrangler deploy --env staging`.
8. Verify `GET /health`, auth challenge, Google login, refresh rotation/replay protection, and per-user memory CRUD using staging-only test identities.
9. Verify Android sign-in and memory sync against the staging Worker. Do not point the installed production app at staging.

The session secret must be a newly generated, high-entropy staging-only value of at least 32 characters. The legacy client token must also be staging-only. Never paste either value into chat, source files, issue comments, or logs.

## Android OAuth and build configuration

- Android application ID: `com.lala360.app`.
- Google Android OAuth configuration must use the package ID and the SHA-1 fingerprint of the exact signing certificate used by the staging APK.
- The Web OAuth client ID must match the value configured in the staging Worker.
- Gradle reads the public Web client ID from `LALA360_GOOGLE_WEB_CLIENT_ID`. The current CI workflow's Gradle invocation must be checked before assuming this property is injected; do not place a client secret in Gradle or the APK.
- Do not reuse the production signing identity or production OAuth client without a deliberate review.

## Verification and rollback

Before any deployment, capture the current staging Worker version and migration list. After deployment, run the staging smoke tests and inspect logs for authentication or D1 errors without printing tokens or personal memory content.

If the staging deployment fails, redeploy the previously recorded staging Worker version. Do not run destructive down migrations. Preserve the staging D1 database for diagnosis unless a separately approved data-removal plan exists.

## Explicitly out of scope

- Production Worker, production D1, production secrets, production OAuth configuration, and production APK release.
- KVKK/legal approval for cross-border personal-data processing.
- Any destructive rollback or deletion of staging data.
