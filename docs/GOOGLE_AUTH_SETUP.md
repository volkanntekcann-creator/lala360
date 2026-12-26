# Google Sign-In staging setup

This guide is for the Lala360 Android staging build. It does not authorize a production change or a D1 migration.

## Current staging values

- Android application ID: `com.lala360.app`
- Google Web OAuth client ID used by Credential Manager and the Worker audience check: `148096020239-o7b4atfb4oeeiadqehdeslcgra5nbv43.apps.googleusercontent.com`
- Worker issuer: `lala360`
- Worker audience: `lala360-api`
- Android CI signing certificate SHA-1: `D1:89:90:DD:49:C4:33:B3:B0:36:C8:2B:29:3A:B6:74:CB:15:D9:20`
- Android CI signing certificate SHA-256: `0D:2C:5E:FF:0A:4E:95:AD:D6:11:65:0B:8A:10:0A:2E:45:8A:4E:D1:58:ED:71:51:3F:36:7C:48:EA:EF:D3:ED`

The CI debug keystore is restored from the Actions cache key `lala360-debug-keystore-v2`; the latest successful build confirmed a cache hit. The SHA-1 above therefore identifies the signing certificate used by the uploaded debug APK, not a production/release signing key.

## Google Cloud Console: Android OAuth client

1. Open the Google Cloud project that owns the Web OAuth client ID above.
2. Open **Google Auth Platform → Clients** (or **APIs & Services → Credentials**, depending on the Console layout).
3. Check whether an Android OAuth client already exists for package `com.lala360.app` and the SHA-1 above.
4. If it does not exist, create an OAuth client with application type **Android**, package name `com.lala360.app`, and SHA-1 certificate fingerprint shown above.
5. Save and verify that the Android client appears in the project. Do not replace or delete the existing Web OAuth client.

The app passes the **Web** client ID to Google Credential Manager as the server client ID. The Android OAuth client associates this Android package/signing certificate with the same Google Cloud project; its client ID is not inserted into the app.

If the OAuth consent screen is in testing mode, add the Google account used for the device test as a test user. Do not publish the consent screen solely to complete this staging test.

## Required staging prerequisites before attempting sign-in

- The staging Worker must be deployed with the matching Web client ID, issuer, audience, and `LALA_SESSION_SECRET`.
- The staging D1 database must have the auth tables from `backend/cloudflare-worker/migrations/0002_create_auth_sessions.sql`.
- The challenge rate limiter binding must be present.
- The Android APK must be built with the Web client ID and signed with the matching debug keystore.

**Important:** migration `0002_create_auth_sessions.sql` is intentionally not applied by this PR. Do not attempt a real Google sign-in until the staging-only migration has been separately reviewed, explicitly approved, applied, and verified. No production migration is covered by this guide.

## Verification sequence

After all prerequisites are independently confirmed:

1. Install the `lala360-debug-apk` artifact from the successful Android Actions run.
2. Save the staging Worker URL in the app.
3. Sign in with a Google account authorized by the consent-screen settings.
4. Verify a challenge is created and consumed once, a session is returned, and the session is stored using Android Keystore.
5. Send a test chat message and verify the authenticated `/v1/chat` request succeeds.
6. Verify refresh-token rotation and logout/revocation.
7. Repeat with memory transfer disabled and confirm no assistant history marked as memory-derived is sent.

Use synthetic test content only. This is a staging verification checklist, not evidence that sign-in or persistent memory is already working.
