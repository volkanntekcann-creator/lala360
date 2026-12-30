# Android Google sign-in integration

## Scope

This change adds Google sign-in to the Android client and connects it to the existing staging OAuth/session API. It does not change the Cloudflare Worker, D1 schema, Vectorize index, staging deployment, or production environment.

## Client flow

1. The app requests a short-lived challenge from `POST /v1/auth/challenge`.
2. Android Credential Manager requests a Google ID token using the Web/server OAuth client ID and the challenge nonce.
3. The app sends `challenge_id` and `id_token` to `POST /v1/auth/google`.
4. The Worker validates the Google token signature, audience, authorized party (when present), expiry, and nonce.
5. The app stores the returned access and refresh tokens in an encrypted session envelope protected by Android Keystore.
6. Authenticated chat and memory requests use the staging `/v1` API. Access tokens are refreshed through `POST /v1/auth/refresh`; sign-out attempts server revocation through `POST /v1/auth/logout`.

## Privacy and account isolation

- The existing offline/local mode remains available from the sign-in screen.
- Existing local chat and memory records are not deleted by sign-in or sign-out.
- Memory transfer remains opt-in and defaults to off.
- When the user explicitly enables memory transfer, queued memory mutations are sent to the authenticated account and server-side memories are merged into local storage.
- Memory deletions are sent as deletion operations even when future memory uploads are disabled, so a previously synced note can still be deleted.
- A local device-account binding prevents chat history and memory outbox records from being sent to a different Google account. Account switching is blocked until an explicit local-data transfer/reset flow exists.
- The legacy private-token gateway remains available only in offline/local mode; the authenticated Google session uses `/v1/chat` and `/v1/memories`.

## Build and verification

- App version: `0.3.3` (`versionCode=6`)
- Branch: `feature/android-google-sign-in`
- CI run: https://github.com/volkanntekcann-creator/lala360/actions/runs/52512057996
- Worker tests: 97 passed
- SQLite D1 migration compatibility tests: 16 passed
- Android unit tests: passed
- Debug APK build: passed
- APK signature verification: passed (v2)
- Artifact: `lala360-debug-apk`
- Artifact SHA-256: `d869a5eaaab9740810b507c52841681a872c059cdf6a1ce8b6bc1dab7af65a86`

## Not yet verified

- Google sign-in on the physical Android device.
- End-to-end chat and memory synchronization against staging using the device's actual Google account.
- Release signing certificate registration and production OAuth.
- Production deployment and release are intentionally out of scope.
