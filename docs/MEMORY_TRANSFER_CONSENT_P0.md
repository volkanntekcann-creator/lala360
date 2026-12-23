# Memory Transfer Consent P0

## Permission contract

The Android client sends `memory_permission` as an explicit Boolean on every chat request.

| `memory_permission` | Notes and server-side memory | Assistant history |
| --- | --- | --- |
| Missing or invalid | Discarded; no retrieval is run | Entire history is discarded |
| `false` | Discarded; no retrieval is run | Preserve the client-filtered history |
| `true` | Permitted notes and authenticated server retrieval may be used | Preserve history |

The Worker does not infer permission from the presence of note IDs or note objects. Only the Boolean value `true` enables memory. A missing or malformed field is treated as a legacy client and fails closed. The `false` path deliberately preserves history because the new Android client has already removed memory-derived and unknown-provenance assistant messages.

## Android message record

New chat records retain the existing `text` and `fromUser` fields and add one provenance field: `memorySource`.

Allowed values:
- `none`: no saved memory notes were supplied to response generation.
- `local`: local reply logic used saved notes.
- `model`: saved notes were supplied to the model.
- `unknown`: legacy assistant record or unrecognized provenance.

Legacy records remain readable. A legacy user message is normalized to `none`; a legacy assistant message without `memorySource` becomes `unknown`. No second `memoryUsed` field is introduced.

When permission is off, the client retains user messages and assistant messages marked `none`. It excludes assistant messages marked `local`, `model`, or `unknown` from outgoing history. Excluded messages remain visible in the local chat transcript.

The assistant badge is shown for `local` and `model` messages and reads exactly: **Hafıza notlarıyla yanıtlandı**. The marker means notes were supplied to response generation; it does not claim a measurable causal attribution.

## Rollback and release compatibility

The current Android baseline is versionCode 2. This consent release increments to versionCode 3 / versionName 0.3.0.

Do not roll back by distributing an APK with a lower versionCode. If the release must be corrected or behavior must be reverted, prepare a forward-fix APK with a higher versionCode (versionCode 4 or greater), preserve the `memorySource` decoder, and keep the Worker fail-closed permission contract. Do not restore implicit memory transfer. Existing local records remain readable across the forward-fix release.

Worker rollback must not restore a build that silently accepts notes without explicit permission. If a Worker code rollback is needed, deploy a corrected Worker revision that preserves the three-state permission contract. Production deployment remains a separate approval gate.

## Verification

- Worker tests use fake AI bindings with fixed synthetic replies; no live model calls are required.
- Tests cover missing/invalid, `false`, and `true` permission for both `/chat` and `/v1/chat`.
- Android unit tests cover legacy decoding, provenance normalization, single-field persistence, history filtering, and the exact outgoing request after permission is switched OFF following a synthetic memory-derived answer.
- All people and memory examples in this change are fictional and synthetic.
