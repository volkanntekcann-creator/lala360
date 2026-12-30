# Google session foundation and UI integration — staged migration

## Current scope

This branch is based directly on current `main`. Stage 1 adds the isolated Android Google-session client and encrypted session vault. Stage 2 adds sign-in/sign-out controls to the existing Settings screen.

Included:
- Google Credential Manager challenge/nonce sign-in client.
- HTTPS-only auth endpoint validation and bounded session TTL validation.
- Android Keystore-backed encrypted session storage with a dedicated alias and SharedPreferences key.
- Session load/save/clear lifecycle in `MainActivity`.
- Google sign-in and sign-out controls in Settings, with visible error details.
- Public Web OAuth client ID supplied through Gradle property `LALA360_GOOGLE_WEB_CLIENT_ID`, exposed as `BuildConfig.GOOGLE_WEB_CLIENT_ID`. When omitted, Google sign-in stays disabled.
- Unit tests for session persistence, expiry validation, and Worker response-envelope handling.

## Compatibility preserved

- Existing `LivingUniverseOrb`, visual design, and local-first memory remain unchanged.
- App version remains `versionCode 6`, `versionName 0.3.3`.
- Existing legacy `/chat` transport remains unchanged.
- The legacy client-token vault and its Keystore alias remain separate from the Google session vault.
- No existing Google ID-token verification logic in Worker `auth_api.js` has been changed.

## Explicitly not enabled

Google sign-in currently establishes and stores a user session only. It does **not** switch chat traffic to `/v1/chat`, does not send chat history or local notes through the Google session, and does not activate agent tools.

The authenticated chat integration is deliberately deferred because the current client-supplied `memory_permission` Boolean is not an authoritative server-side consent record. Agent memory access must remain disabled until consent is stored and checked server-side against the authenticated user, with fail-closed behavior.

## OAuth configuration prerequisites

1. Configure the Web OAuth client ID as Gradle property `LALA360_GOOGLE_WEB_CLIENT_ID`. This is a public OAuth client identifier, not a secret.
2. Verify the Android OAuth client for package `com.lala360.app` and the exact signing certificate SHA-1.
3. Configure the matching `GOOGLE_ANDROID_CLIENT_ID` on the staging Worker.
4. Confirm staging Worker auth variables, challenge rate limiter, and D1 auth tables are correctly configured.
5. Only then test Google sign-in on a physical Android device against staging.

The repository does not contain verified evidence that the Google Cloud Android OAuth client registration and package/SHA-1 pairing have been completed. Do not guess these values or enable production sign-in.

## Validation status

Stage 1 CI run:
- Android CI: run `52780839639` — successful.
- Lala360 Maintenance Watchdog: run `52780839707` — successful.
- Worker tests, D1 migration compatibility, Android unit tests, debug APK build, APK signature verification, and artifact upload all passed in that run.

Stage 2 changes have been pushed after those runs. Their CI must be checked separately. No physical-device Google sign-in, staging end-to-end test, production deployment, merge, or release is claimed.

## Next gates

1. Pass the new Stage 2 CI run and inspect any failing logs.
2. Review OAuth client ID and Android signing-certificate configuration without exposing secrets.
3. Test sign-in and sign-out on a physical Android device against staging.
4. Only after server-side consent authority is implemented and reviewed, design a separate authenticated chat migration.
