import test from "node:test";
import assert from "node:assert/strict";
import { mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { runCycle } from "./run_lab.mjs";

const ROOT = path.dirname(new URL(import.meta.url).pathname);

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

test("cycle automatically consumes a persisted retrieval benchmark result", async () => {
  const stateDir = await mkdtemp(path.join(os.tmpdir(), "memory-lab-results-"));
  try {
    const dataset = JSON.parse(await readFile(path.join(ROOT, "dataset.tr.json"), "utf8"));
    const rankings = Object.fromEntries(dataset.retrieval_cases.map(item => [
      item.id,
      [...item.relevant_memory_ids, ...dataset.memory_facts
        .map(fact => fact.id).filter(id => !item.relevant_memory_ids.includes(id))]
    ]));
    await writeFile(path.join(stateDir, "latest-retrieval.json"), JSON.stringify(rankings), "utf8");

    const state = await runCycle({ stateDir });
    assert.deepEqual(state.retrieval_summary, {
      recall_at_k: 1,
      mrr: 1,
      ndcg_at_k: 1
    });
    assert.ok(!state.next_actions.some(item => item.id === "run-retrieval-benchmark"));
    assert.ok(state.next_actions.some(item => item.id === "run-robustness-and-latency"));
  } finally {
    await rm(stateDir, { recursive: true, force: true });
  }
});
