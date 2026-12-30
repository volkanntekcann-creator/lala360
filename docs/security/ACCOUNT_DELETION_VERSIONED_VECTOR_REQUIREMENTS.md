# Account deletion requirements for versioned Vectorize cleanup

Status: design requirement only. This document does not claim that an account-deletion endpoint or coordinator exists.

## Required deletion invariant

An account deletion operation must not report completion while any vector belonging to the account may still exist in Vectorize or while any cleanup job for the account is pending, processing, or failed.

## Required sequence

1. Revoke the account's sessions and prevent new memory writes/re-indexing.
2. Create durable deletion/tombstone state for every memory before removing D1 source rows.
3. Enqueue exact persisted vector IDs from `memory_vector_sync` and all rows in `memory_vector_orphan_cleanup`. Do not derive only the legacy deterministic vector ID.
4. Drain both `memory_vector_cleanup` and `memory_vector_orphan_cleanup`. A failed job is not success; retry or escalate it and keep deletion status incomplete.
5. Reconcile the account's Vectorize namespace/filter and verify no vectors remain for its tenant key. This must use a server-side identity/tenant key and must not expose vector IDs to the client.
6. Only after physical cleanup is verified, remove completed cleanup audit rows, tombstones, sync metadata, consent/audit records, memories, and remaining account data according to the approved retention/legal-hold policy.
7. Record a minimal deletion audit event without retaining the deleted content or secrets.

## Versioned orphan queue requirements

- `memory_vector_orphan_cleanup` is independent of tombstone retention and must be included in every account-level deletion inventory.
- Rows with `pending`, `processing`, or `failed` status block deletion completion.
- Completed rows may be purged by the bounded 90-day retention task or by a verified account-deletion workflow.
- The cleanup queue's delete guard intentionally prevents deleting incomplete work. Account deletion must not bypass this guard by dropping or truncating the table.
- Any future account deletion implementation must include deterministic synthetic tests for pending, processing, failed, and completed orphan jobs, plus a post-deletion Vectorize verification test.

## Current implementation boundary

PR #191 adds the versioned orphan queue and scheduled cleanup/retention. The repository state reviewed for this change does not establish a complete account-deletion endpoint/coordinator or a live Vectorize account-wide verification procedure. Those remain separate implementation and verification gates.
