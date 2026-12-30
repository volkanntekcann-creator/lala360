const RETRY_DELAYS_MS = [60_000, 300_000, 900_000, 3_600_000, 21_600_000];
const MAX_ATTEMPTS = RETRY_DELAYS_MS.length + 1;

async function processQueue(env, table, clearCurrentSync, options = {}) {
  if (!env?.DB || typeof env.DB.prepare !== "function" ||
      !env?.MEMORY_INDEX || typeof env.MEMORY_INDEX.deleteByIds !== "function") {
    return { processed: 0, skipped: true };
  }
  const now = options.now ? new Date(options.now) : new Date();
  const nowIso = now.toISOString();
  const leaseUntil = new Date(now.getTime() + 5 * 60_000).toISOString();
  const limit = Math.min(Math.max(Number(options.limit) || 25, 1), 50);
  const due = await env.DB.prepare(
    `SELECT id, user_id, memory_id, vector_id, attempts FROM ${table} WHERE (status = 'pending' AND next_attempt_at <= ?) OR (status = 'processing' AND lease_until <= ?) ORDER BY next_attempt_at ASC LIMIT ?`
  ).bind(nowIso, nowIso, limit).all();
  let processed = 0;

  for (const job of due.results || []) {
    const leaseToken = crypto.randomUUID();
    const claim = await env.DB.prepare(
      `UPDATE ${table} SET status = 'processing', lease_until = ?, lease_token = ? WHERE id = ? AND ((status = 'pending' AND next_attempt_at <= ?) OR (status = 'processing' AND lease_until <= ?))`
    ).bind(leaseUntil, leaseToken, job.id, nowIso, nowIso).run();
    if (!claim.meta || claim.meta.changes !== 1) continue;

    try {
      await env.MEMORY_INDEX.deleteByIds([job.vector_id]);
      const statements = [
        env.DB.prepare(
          `UPDATE ${table} SET status = 'completed', completed_at = ?, lease_until = NULL WHERE id = ? AND status = 'processing' AND lease_token = ? AND lease_until > ?`
        ).bind(nowIso, job.id, leaseToken, nowIso)
      ];
      if (clearCurrentSync) {
        statements.push(env.DB.prepare(
          `DELETE FROM memory_vector_sync WHERE user_id = ? AND memory_id = ? AND (vector_id = ? OR vector_id IS NULL) AND EXISTS (SELECT 1 FROM ${table} WHERE id = ? AND status = 'completed' AND lease_token = ?)`
        ).bind(job.user_id, job.memory_id, job.vector_id, job.id, leaseToken));
      }
      await env.DB.batch(statements);
    } catch {
      const attempts = Number(job.attempts || 0) + 1;
      const terminal = attempts >= MAX_ATTEMPTS;
      const nextAttempt = terminal
        ? nowIso
        : new Date(now.getTime() + RETRY_DELAYS_MS[attempts - 1]).toISOString();
      const failureUpdate = await env.DB.prepare(
        `UPDATE ${table} SET status = ?, attempts = ?, next_attempt_at = ?, lease_until = NULL, last_error_code = 'VECTOR_DELETE_FAILED' WHERE id = ? AND status = 'processing' AND lease_token = ? AND lease_until > ?`
      ).bind(terminal ? "failed" : "pending", attempts, nextAttempt, job.id, leaseToken, nowIso).run();
      if (terminal && failureUpdate?.meta?.changes === 1) {
        // A synthetic Error makes the terminal event detectable by Workers Issues.
        // It contains no user, memory, vector, or provider-error details.
        console.error(new Error("LALA360_VECTOR_CLEANUP_TERMINAL_FAILURE"));
      }
    }
    processed += 1;
  }
  return { processed, skipped: false };
}

export async function processVectorCleanupQueue(env, options = {}) {
  return processQueue(env, "memory_vector_cleanup", true, options);
}

export async function processVectorOrphanCleanupQueue(env, options = {}) {
  return processQueue(env, "memory_vector_orphan_cleanup", false, options);
}


/**
 * Retain completed orphan cleanup audit rows for 90 days, then purge them in
 * bounded batches. Pending, processing, and failed work is never eligible.
 */
export async function purgeCompletedOrphanCleanupRecords(env, options = {}) {
  if (!env?.DB || typeof env.DB.prepare !== "function") {
    return { deleted: 0, skipped: true };
  }
  const now = options.now ? new Date(options.now) : new Date();
  const retentionDays = Math.min(Math.max(Number(options.retentionDays) || 90, 90), 365);
  const cutoff = new Date(now.getTime() - retentionDays * 24 * 60 * 60_000).toISOString();
  const limit = Math.min(Math.max(Number(options.limit) || 100, 1), 500);
  try {
    const result = await env.DB.prepare(
      "DELETE FROM memory_vector_orphan_cleanup WHERE id IN (SELECT id FROM memory_vector_orphan_cleanup WHERE status = 'completed' AND completed_at IS NOT NULL AND completed_at <= ? ORDER BY completed_at ASC LIMIT ?)"
    ).bind(cutoff, limit).run();
    return { deleted: Number(result?.meta?.changes || 0), skipped: false };
  } catch {
    // Missing migration/table or a transient D1 error must not disrupt cleanup.
    return { deleted: 0, skipped: true };
  }
}
