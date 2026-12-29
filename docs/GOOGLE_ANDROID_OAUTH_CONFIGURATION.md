# Google Android OAuth client configuration

Lala360 validates the Google ID token audience against `GOOGLE_WEB_CLIENT_ID` (the server/Web OAuth client ID).

Android Credential Manager tokens may also include an `azp` (authorized party) claim identifying the Android OAuth client. When that claim is present, the Worker requires an exact match with `GOOGLE_ANDROID_CLIENT_ID`. If the Android client ID is absent or mismatched, authentication fails closed. This value is a public OAuth client ID, not a secret.

Before enabling Google sign-in on a real Android build:

1. In the Google Cloud project used by the Web OAuth client, create or verify an Android OAuth client.
2. Register the exact application ID: `com.lala360.app`.
3. Register the SHA-1 signing certificate fingerprint for the APK being tested. CI debug builds use the repository's cached CI debug keystore; a separately signed build requires its own fingerprint registration.
4. Set `GOOGLE_ANDROID_CLIENT_ID` in the staging Worker configuration to that Android OAuth client ID.
5. Deploy only to staging and verify sign-in on the target Android device.

Verified configuration used by the current staging integration:

- Android package: `com.lala360.app`
- Web/server OAuth client ID: `148096020239-o7b4atfb4oeeiadqehdeslcgra5nbv43.apps.googleusercontent.com`
- Android OAuth client ID: `148096020239-mikotmva7bvm34ci19h9uen1u8l16bk3.apps.googleusercontent.com`
- CI debug certificate SHA-1: `D1:89:90:DD:49:C4:33:B3:B0:36:C8:2B:29:3A:B6:74:CB:15:D9:20`

The user verified the Android OAuth client, package name, and CI SHA-1 registration in Google Cloud Console. The Worker validates the Web client as `aud` and, when present, the Android client as `azp`. Client IDs are public identifiers, not secrets. A release-signed APK will require its own SHA-1 registration before that build can authenticate.
