# Google Android OAuth client configuration

Lala360 validates the Google ID token audience against `GOOGLE_WEB_CLIENT_ID` (the server/Web OAuth client ID).

Android Credential Manager tokens may also include an `azp` (authorized party) claim identifying the Android OAuth client. When that claim is present, the Worker requires an exact match with `GOOGLE_ANDROID_CLIENT_ID`. If the Android client ID is absent or mismatched, authentication fails closed. This value is a public OAuth client ID, not a secret.

Before enabling Google sign-in on a real Android build:

1. In the Google Cloud project used by the Web OAuth client, create or verify an Android OAuth client.
2. Register the exact application ID: `com.lala360.app`.
3. Register the SHA-1 signing certificate fingerprint for the APK being tested. CI debug builds use the repository's cached CI debug keystore; a separately signed build requires its own fingerprint registration.
4. Set `GOOGLE_ANDROID_CLIENT_ID` in the staging Worker configuration to that Android OAuth client ID.
5. Deploy only to staging and verify sign-in on the target Android device.

Do not copy a guessed client ID or use the Web client ID as the Android client ID. The current repository does not contain verified evidence of the Google Cloud Android OAuth client registration or its package/SHA-1 pairing.
