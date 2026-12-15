# Lala360 AI Gateway + Persistent Memory

Cloudflare Worker provides the AI chat gateway and a private single-user memory API backed by Cloudflare D1. A separate Railway/FastAPI service is not required.

## Cloudflare resources

- Workers AI binding: `AI`.
- D1 binding: `DB`, database name `lala360-memory`.
- Worker variable: `AI_MODEL`.
- Worker variable: `LALA_MEMORY_USER_ID` (private single-user deployment only).
- Secret: `LALA_CLIENT_TOKEN`.

Create the D1 database in Cloudflare, replace the placeholder `database_id` in `wrangler.toml`, then apply migrations and deploy:

```bash
npx wrangler d1 create lala360-memory
npx wrangler d1 migrations apply lala360-memory --remote --config wrangler.toml
npx wrangler secret put LALA_CLIENT_TOKEN --config wrangler.toml
npx wrangler deploy --config wrangler.toml
```

The migration creates a `memories` table indexed by `user_id`. Never commit real credentials.

## Android configuration

In the private test build, set both the AI gateway and memory API URL to the same Worker HTTPS address. Use the same private bearer token in both token fields. Memory API endpoints:

- `GET /memories`
- `POST /memories` JSON: `{"content":"...","type":"manual"}`
- `PUT /memories/{id}` JSON: `{"content":"...","type":"manual"}`
- `DELETE /memories/{id}`

The Android client stores the note title and detail as a JSON string in `content`. The Worker stores records in D1 and scopes every query to `LALA_MEMORY_USER_ID`.

## Security boundary

This is a controlled single-user test. The bearer token is stored in the Android app and can be extracted from an APK. Do not distribute this build publicly. Before multi-user release, implement per-user authentication, token-to-user mapping, rate limits/quotas, abuse monitoring, and a privacy policy. D1 access is never exposed directly to the Android client.
