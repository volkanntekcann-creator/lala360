import test from "node:test";
import assert from "node:assert/strict";
import { reconcileExperimentQueue } from "./experiment_queue.mjs";

test("queue creates pending actions in priority order", () => {
  const queue = reconcileExperimentQueue(null, [
    { id: "grow", priority: "medium", reason: "small", requires: "more cases" },
    { id: "mutation", priority: "critical", reason: "missing", requires: "results" }
  ], "2026-12-20T10:00:00.000Z");

  assert.deepEqual(queue.items.map(item => item.id), ["mutation", "grow"]);
  assert.equal(queue.pending_count, 2);
  assert.equal(queue.items[0].status, "pending");
});

test("queue resolves actions that no longer appear in the plan and preserves completed work", () => {
  const previous = {
    items: [
      { id: "retrieval", priority: "high", status: "pending", created_at: "old" },
      { id: "dataset", priority: "medium", status: "completed", created_at: "older" }
    ]
  };
  const queue = reconcileExperimentQueue(previous, [], "2026-12-20T11:00:00.000Z");

  assert.equal(queue.pending_count, 0);
  assert.equal(queue.resolved_count, 2);
  assert.equal(queue.items.find(item => item.id === "retrieval").status, "resolved");
  assert.equal(queue.items.find(item => item.id === "dataset").status, "completed");
});
