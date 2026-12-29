const RETRY_DELAYS_MS = [60_000, 300_000, 900_000, 3_600_000, 21_600_000];
const MAX_ATTEMPTS = RETRY_DELAYS_MS.length + 1;

export async function processVectorCleanupQueue(env, options = {}) {
  if (!env?.DB || typeof env.DB.prepare !== "function" ||
      !env?.MEMORY_INDEX || typeof env.MEMORY_INDEX.deleteByIds !== "function") {
    return { processed: 0, skipped: true };
  }
  const now = options.now ? new Date(options.now) : new Date();
  const nowIso = now.toISOString();
  const leaseUntil = new Date(now.getTime() + 5 * 60_000).toISOString();
  const limit = Math.min(Math.max(Number(options.limit) || 25, 1), 50);
  const due = await env.DB.prepare(
    "SELECT id, user_id, memory_id, vector_id, attempts FROM memory_vector_cleanup WHERE (status = 'pending' AND next_attempt_at <= ?) OR (status = 'processing' AND lease_until <= ?) ORDER BY next_attempt_at ASC LIMIT ?"
  ).bind(nowIso, nowIso, limit).all();
  let processed = 0;

  for (const job of due.results || []) {
    const leaseToken = crypto.randomUUID();
    const claim = await env.DB.prepare(
      "UPDATE memory_vector_cleanup SET status = 'processing', lease_until = ?, lease_token = ? WHERE id = ? AND ((status = 'pending' AND next_attempt_at <= ?) OR (status = 'processing' AND lease_until <= ?))"
    ).bind(leaseUntil, leaseToken, job.id, nowIso, nowIso).run();
    if (!claim.meta || claim.meta.changes !== 1) continue;

    try {
      await env.MEMORY_INDEX.deleteByIds([job.vector_id]);
      await env.DB.batch([
        env.DB.prepare(
          "UPDATE memory_vector_cleanup SET status = 'completed', completed_at = ?, lease_until = NULL WHERE id = ? AND status = 'processing' AND lease_token = ? AND lease_until > ?"
        ).bind(nowIso, job.id, leaseToken, nowIso),
        env.DB.prepare(
          "DELETE FROM memory_vector_sync WHERE user_id = ? AND memory_id = ? AND EXISTS (SELECT 1 FROM memory_vector_cleanup WHERE id = ? AND status = 'completed' AND lease_token = ?)"
        ).bind(job.user_id, job.memory_id, job.id, leaseToken)
      ]);
    } catch {
      const attempts = Number(job.attempts || 0) + 1;
      const terminal = attempts >= MAX_ATTEMPTS;
      const nextAttempt = terminal
        ? nowIso
        : new Date(now.getTime() + RETRY_DELAYS_MS[attempts - 1]).toISOString();
      const failureUpdate = await env.DB.prepare(
        "UPDATE memory_vector_cleanup SET status = ?, attempts = ?, next_attempt_at = ?, lease_until = NULL, last_error_code = 'VECTOR_DELETE_FAILED' WHERE id = ? AND status = 'processing' AND lease_token = ? AND lease_until > ?"
      ).bind(terminal ? "failed" : "pending", attempts, nextAttempt, job.id, leaseToken, nowIso).run();
      if (terminal && failureUpdate?.meta?.changes === 1) {
        // Content-free signal for Cloudflare Worker logs; never include user or memory identifiers.
        console.error("Lala360 vector cleanup reached terminal failed state", {
          error_code: "VECTOR_DELETE_FAILED"
        });
      }
    }
    processed += 1;
  }
  return { processed, skipped: false };
}
