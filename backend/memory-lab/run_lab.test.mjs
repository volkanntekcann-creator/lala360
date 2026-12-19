import test from "node:test";
import assert from "node:assert/strict";
import { mkdtemp, readFile, rm } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { runCycle } from "./run_lab.mjs";

test("cycle validates the dataset and persists the experiment queue", async () => {
  const stateDir = await mkdtemp(path.join(os.tmpdir(), "memory-lab-"));
  try {
    const state = await runCycle({ stateDir });
    const queue = JSON.parse(await readFile(path.join(stateDir, "experiment-queue.json"), "utf8"));
    const savedState = JSON.parse(await readFile(path.join(stateDir, "lab-state.json"), "utf8"));

    assert.equal(state.schema_version, 1);
    assert.equal(state.checks[0].id, "dataset-validation");
    assert.equal(state.checks[0].exit_code, 0);
    assert.ok(state.next_actions.some(item => item.id === "run-retrieval-benchmark"));
    assert.ok(state.next_actions.some(item => item.id === "run-mutation-benchmark"));
    assert.equal(queue.pending_count, state.next_actions.length);
    assert.equal(savedState.queue_summary.pending, queue.pending_count);
  } finally {
    await rm(stateDir, { recursive: true, force: true });
  }
});
