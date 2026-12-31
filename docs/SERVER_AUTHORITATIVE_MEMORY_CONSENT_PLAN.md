# Server-Authoritative Memory Consent — Implementation Plan

**Status:** Proposal / implementation not started  
**Date:** 2026-12-30  
**Scope:** Authenticated Lala360 chat and server-side memory retrieval  
**Baseline:** Google session foundation PR #172; current `main` Worker and Android behavior.

## 1. Security decision

Google authentication proves **who the user is**. It does not grant permission to transfer or retrieve that user's stored memories.

The authoritative memory-transfer permission must be stored server-side and bound to the authenticated `userId` derived from the verified Bearer session. A client-supplied `memory_permission` Boolean is never sufficient authority.

Fail-closed invariant:

`effectiveMemoryAccess = serverConsent.enabled === true AND request.memory_permission === true`

If the server consent row is missing, malformed, unavailable, expired by policy, or cannot be read, effective access is false. If the request flag is missing, invalid, or false, effective access is also false. The request flag is an additional per-request opt-out, not a grant.

No Google sign-in flow, refresh, or session restoration may enable memory access.

## 2. Current baseline and constraints

- PR #172 is the preferred Google-session foundation. Its own description explicitly defers authenticated chat and agent memory access until authoritative user-bound server consent exists.
- Current Android `ChatMessage.kt` filters assistant history whose `memorySource` is not `none` when local memory transfer is disabled.
- Current Worker `v1.js` currently derives `memoryAllowed` from the client Boolean alone before accepting memory IDs and invoking vector retrieval. This is the trust-boundary gap to close.
- Worker chat loads candidate memory IDs from D1 using the authenticated `userId`; vector retrieval is also performed server-side. Preserve this user scoping and deleted-memory tombstone check.
- Current migrations on `main` end at `0006_add_memory_updated_index.sql`. PR #151 separately proposes migration `0007_memory_vector_cleanup.sql`. Do not allocate a competing migration number: sequence the consent migration after the accepted migration chain is reconciled.
- Do not copy PR #167's broad `MainActivity.kt` replacement. Preserve current stop-speech behavior, local memory handling, and existing token vault separation.

## 3. Proposed server data model

Create a current-state table keyed only by authenticated user identity:

- `user_id TEXT PRIMARY KEY`
- `enabled INTEGER NOT NULL CHECK (enabled IN (0,1))`
- `consent_version TEXT NOT NULL`
- `updated_at TEXT NOT NULL`

Also create a minimal append-only consent event table for explicit grant/revocation evidence:

- opaque event ID
- `user_id`
- `enabled`
- `consent_version`
- `source` (allowlisted value such as `android_app`)
- `created_at`

Store no memory contents, Google profile data, email, access token, or raw device identifiers in consent records. The user ID must come from authenticated session context, never from request JSON.

Missing current-state row means disabled. Do not backfill existing accounts to enabled. Existing local preferences do not constitute server consent.

## 4. Proposed authenticated API

Use a dedicated privacy route, separate from Google authentication:

- `GET /v1/privacy/memory-consent`: return current state for the authenticated user; missing row returns `enabled:false` and the current consent version.
- `PUT /v1/privacy/memory-consent`: accept only `enabled:boolean` and an explicitly supported `consent_version`; derive `user_id` from the Bearer session. Reject unknown fields or invalid versions. Write current state and append an event atomically.
- No public route, query parameter, or client-provided user ID may read or change another user's consent.

A revocation must become effective for the next chat request after the PUT succeeds. If the server cannot persist a revocation, the app must display that revocation was not confirmed and locally suppress memory transfer until it can synchronize. Never claim revocation succeeded on a local-only change.

## 5. Worker enforcement

In `handleChat`:

1. Authenticate the request as today.
2. Read the consent row by `identity.userId`.
3. Compute effective access using the fail-closed invariant above.
4. If effective access is false:
   - ignore/reject client memory IDs;
   - do not call Vectorize retrieval;
   - do not load stored memory content into model context;
   - return `memory_source: "none"`;
   - retain only the clean, user-filtered conversation history permitted by the existing provenance rules.
5. If effective access is true:
   - preserve the existing D1 user scoping and deletion tombstone checks;
   - preserve the maximum memory count and retrieval top-K bounds;
   - return memory provenance only when memory content was actually used.
6. If consent storage is unavailable or the query fails, continue in no-memory mode or return a safe service error; never fall back to client authority.

Do not change the legacy `/chat` transport as part of this work. Authenticated memory use belongs to `/v1/chat` only.

## 6. Android behavior

- Keep Google sign-in independent from consent state.
- After sign-in/session restore, fetch server consent. A missing or failed response is shown as disabled/unknown and blocks transfer.
- The consent switch must describe the data use plainly and require an explicit user action.
- On enable, call the consent API and show enabled only after server confirmation.
- On disable, immediately stop sending memory context locally, call the server revocation API, and show whether server revocation was confirmed. If the request fails, keep local transfer off and clearly show that server confirmation is pending.
- Do not infer consent from a prior local Boolean, app installation, Google login, or terms acceptance.
- Keep the existing per-request `memory_permission:false` as an additional local safety switch. `true` cannot override server-side disabled consent.
- Preserve `ChatScreen` speech stop controls and existing memory deletion behavior.

## 7. Required tests / release gates

### Worker tests
- No consent row + request true => no memory IDs, no Vectorize call, no memory context.
- Consent false + request true => no memory context.
- Consent true + request false => no memory context.
- Consent true + request true => only same-user, non-deleted memories can be used.
- Invalid/missing request Boolean => no memory access.
- Consent DB read failure => fail closed.
- User A cannot read or update user B consent.
- Request body `user_id` is ignored/rejected.
- Revocation is effective on the immediately following request.
- Repeated grant/revoke calls preserve event history and current state.
- Deleted memory tombstones remain authoritative.
- Existing chat size, history count, memory count and retrieval bounds remain enforced.

### Android tests
- Sign-in never enables consent.
- Missing/failed consent fetch defaults to disabled.
- Enable UI changes only after server confirmation.
- Revocation locally blocks transfer immediately.
- Server revocation failure is visible and never reported as confirmed.
- Session refresh does not modify consent.
- Memory-disabled history filtering continues to remove assistant replies with non-`none` provenance.
- Existing TTS stop behavior remains present.

### Integration / staging gates
- Use synthetic test accounts and synthetic memory only.
- Verify D1 rows are user-isolated.
- Verify Worker logs contain no consent payloads, memory contents, tokens, or raw personal data.
- Test opt-in, chat retrieval, opt-out, then retry the same chat and confirm no deleted/disabled memory is returned.
- No production migration or deployment until separately approved.

## 8. Implementation sequence

1. Reconcile PR #151's migration #0007 with the main migration chain; reserve the next migration number for consent.
2. Implement consent schema and isolated Worker module/API.
3. Add Worker unit tests and run the full Worker suite.
4. Add authoritative consent enforcement to `/v1/chat`; run fail-closed and cross-account tests.
5. Implement Android consent API client and Settings state without changing Google sign-in behavior.
6. Add Android tests and verify speech stop / memory deletion regressions.
7. Build a staging-only integration package and test with synthetic accounts.
8. Review security evidence, then request explicit approval for any staging migration/deployment. Production remains separately gated.

## 9. Non-goals

- No agent tools or autonomous actions.
- No automatic memory synchronization or background listening.
- No transfer of local notes merely because a user signed in.
- No production migration/deployment.
- No merge or closure of PR #172, #167, or #151 as part of this plan.

## 10. Acceptance criteria

The work is ready for staging review only when every Worker and Android test above passes, disabled/missing consent demonstrably results in zero stored-memory retrieval, cross-account isolation is proven, revocation takes effect on the next request, and current TTS/memory deletion behavior remains intact.
