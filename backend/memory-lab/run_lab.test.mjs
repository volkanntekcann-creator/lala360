import test from "node:test";
import assert from "node:assert/strict";
import { runCycle } from "./run_lab.mjs";

test("cycle validates the dataset and records missing experiment outputs as next actions", async () => {
  const state = await runCycle();
  assert.equal(state.schema_version, 1);
  assert.equal(state.checks[0].id, "dataset-validation");
  assert.equal(state.checks[0].exit_code, 0);
  assert.ok(state.next_actions.some(item => item.id === "run-retrieval-benchmark"));
  assert.ok(state.next_actions.some(item => item.id === "run-mutation-benchmark"));
});
