# Google session foundation migration — stage 1

## Scope

This branch is based on the current `main` commit and carries only the isolated Android Google-session client and encrypted session-vault foundation from PR #122.

Included:
- Google Credential Manager challenge/nonce sign-in client.
- HTTPS-only session endpoint validation.
- Access/refresh token response validation.
- Android Keystore-backed encrypted session storage using a dedicated key alias.
- Unit tests for session persistence and Worker response-envelope handling.
- Credential Manager dependencies.

Intentionally not included:
- No changes to `MainActivity` or the existing Lala360 interface.
- No changes to LivingUniverseOrb, local memory, outbox, chat history, or existing legacy `/chat` gateway.
- No authenticated chat wiring and no `AuthenticatedChatGateway`.
- No Worker, D1, Vectorize, migration, secret, Wrangler, staging, or production changes.
- No deployment, merge, or release.

## Security gates before integration

1. The existing main-branch Google ID-token validation remains authoritative. In particular, strict `aud` and configured `azp` checks must not be weakened.
2. Client-supplied `memory_permission` is not an authoritative consent source. Authenticated chat and agent memory access remain disabled until a server-side, user-bound consent record and fail-closed authorization path exist.
3. The session vault uses a dedicated Android Keystore alias and a separate SharedPreferences key; it does not overwrite the legacy client-token vault.
4. Google live sign-in has not been verified on a physical device by this change.
5. Staging Worker runtime configuration and live end-to-end sign-in remain separate verification tasks.

## Next stage

After CI and code review, integrate the sign-in controls into the current `MainActivity` without replacing the current UI or local-first memory behavior. Keep the existing `/chat` route as a compatibility fallback until the authenticated route is independently validated. Do not enable authenticated chat until server-side memory consent is authoritative.

## Validation status

This document describes intended boundaries, not completed runtime validation. CI results must be checked on this branch after the PR is opened. No physical-device or production validation is claimed.
