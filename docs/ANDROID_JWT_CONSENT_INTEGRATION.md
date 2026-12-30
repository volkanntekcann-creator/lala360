# Android Google JWT session and server consent integration

## Scope
- Uses Google Credential Manager with the Worker challenge/nonce flow.
- Stores access/refresh tokens in an Android Keystore-backed encrypted session vault, separate from the legacy client-token vault.
- Refreshes access tokens when they have 60 seconds or less remaining; a 401 retries once after refresh. Invalid/reused refresh tokens clear the local session and require sign-in again.
- Authenticated chat uses `POST /v1/chat`; server consent uses `GET|PUT /v1/privacy/memory-consent`.
- Consent defaults OFF in the Android client until the authenticated server GET succeeds. A failed GET remains OFF.
- Enabling consent updates the server first; only a confirmed server response enables local use.
- Disabling consent immediately blocks memory context in this client and records a per-account local retry marker if remote revocation fails. The next sign-in for that same account retries revocation before reading consent.
- Session tokens and ID tokens are not logged. API errors expose only HTTP status and server error code; they do not include request or token bodies.
- If an authenticated request cannot refresh its session, it fails closed and never falls back to the shared legacy token route.

## Memory data boundary
The app's current saved notes remain local. This PR does not upload raw local memory content. Authenticated chat sends only message/history and the explicit permission boolean; server-side retrieval may use only memories already stored for that authenticated account in D1/Vectorize. Local memory synchronization and outbox delivery remain a separate implementation task. Therefore enabling server consent does not imply that existing phone-local notes have been synchronized.

## Compatibility
- Existing local chat and memory storage are preserved.
- Existing TTS stop controls and speech input remain unchanged.
- Legacy `/chat` remains available as a compatibility route for users not signed in. The Android request no longer sends local memory notes to that shared-token route.
- The debug APK keeps the existing `.test` application ID suffix and does not replace the installed app. Therefore Google Cloud's Android OAuth client used for this debug APK must be registered for package `com.lala360.app.test` and the exact CI debug signing certificate; a release client for `com.lala360.app` is separate.
- The Web OAuth client ID is a public OAuth identifier read from the staging Wrangler vars for CI; no OAuth secret or session secret is embedded.

## Validation boundaries
- CI validates compilation, unit tests, Worker tests, SQLite migrations, APK packaging and signature.
- This does not prove Google Cloud OAuth registration for debug package `com.lala360.app.test` plus its SHA-1, live Cloudflare staging secrets/bindings, live D1/Vectorize, or physical-device sign-in.
- No remote migration or staging/production deployment is part of this PR.
