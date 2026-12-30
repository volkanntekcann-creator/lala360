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

Stage 1 CI:
- Android CI: run `52780839639` — successful.
- Lala360 Maintenance Watchdog: run `52780839707` — successful.

Stage 2 CI on commit `80d4559d3715b7dd4c53b53db138c3930b0857e3`:
- Android CI: run `52783055118` — successful. Worker tests, D1 migration compatibility, Android unit tests, debug APK build, APK signature verification, and artifact upload passed.
- Lala360 Maintenance Watchdog: run `52783054921` — successful. Worker tests, memory-lab validation/regression checks, Android unit tests, debug APK build, APK signature verification, and artifact upload passed.

The Android CI APK signing certificate reported by the successful run has SHA-1 fingerprint `D1:89:90:DD:49:C4:33:B3:B0:36:C8:2B:29:3A:B6:74:CB:15:D9:20` (SHA-256 `0D:2C:5E:FF:0A:4E:95:AD:D6:11:65:0B:8A:10:0A:2E:45:8A:4E:D1:58:ED:71:51:3F:36:7C:48:EA:EF:D3:ED`). This is the cached Android CI debug keystore used by the Android CI job. The Maintenance Watchdog creates a separate ephemeral key and its APK fingerprint must not be registered as the Android OAuth certificate for the Android CI artifact. Confirm that the Android CI cache remains stable before relying on this fingerprint for future builds.

Repository configuration review:
- `wrangler.staging.toml` declares the staging Worker name, D1 binding, challenge rate-limit binding, session issuer/audience, and public Google Web/Android OAuth client IDs.
- `auth_api.js` requires `GOOGLE_WEB_CLIENT_ID`, `LALA_SESSION_SECRET` (at least 32 characters), `LALA_SESSION_ISSUER`, `LALA_SESSION_AUDIENCE`, D1, and the challenge rate limiter. `GOOGLE_ANDROID_CLIENT_ID` is required when the ID token contains `azp`.
- `wrangler.toml` for the production Worker does not declare the D1/auth variables or Google OAuth IDs in the checked-in file. This is not proof that Cloudflare dashboard secrets/bindings are absent; production sign-in is not validated and must remain disabled until the live configuration is verified.
- The Cloudflare PR preview reported a failed build for service `volkan-os` and `Not deployed`. The repository Worker names are `lala360` and `lala360-staging`; the mismatch is unresolved. No Worker deployment is claimed.

No physical-device Google sign-in, staging end-to-end test, production deployment, merge, or release is claimed.

## Next gates

1. Verify the Android OAuth client in Google Cloud uses package `com.lala360.app` and the Android CI debug certificate SHA-1 above. Also verify the Web client ID supplied to the Android build matches the staging Worker configuration.
2. Verify the actual Cloudflare staging Worker bindings/secrets and D1 migration state without exposing secret values.
3. Build/install the Android CI APK and test sign-in/sign-out on a physical device against staging.
4. Resolve the Cloudflare `volkan-os` integration mismatch separately; do not rename Workers or change deployment configuration without a scoped review.
5. Only after authoritative server-side memory consent is implemented and reviewed, design a separate authenticated chat migration.
