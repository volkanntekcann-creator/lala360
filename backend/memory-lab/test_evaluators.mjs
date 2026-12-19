import { spawnSync } from "node:child_process";
import { mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";

const root = resolve(new URL(".", import.meta.url).pathname);
const dataset = JSON.parse(await readFile(join(root, "dataset.tr.json"), "utf8"));
const temp = await mkdtemp(join(tmpdir(), "lala-memory-lab-"));
const run = (script, args = []) => spawnSync(process.execPath, [join(root, script), ...args], {
  encoding: "utf8"
});
const writeJson = async (name, value) => {
  const path = join(temp, name);
  await writeFile(path, JSON.stringify(value), "utf8");
  return path;
};
const assert = (condition, message) => {
  if (!condition) throw new Error(message);
};

try {
  const validation = run("validate_dataset.mjs");
  assert(validation.status === 0, "Dataset validation failed: " + validation.stderr + validation.stdout);

  const perfect = Object.fromEntries(dataset.retrieval_cases.map(item => [
    item.id,
    [...item.relevant_memory_ids, ...dataset.memory_facts
      .map(fact => fact.id).filter(id => !item.relevant_memory_ids.includes(id))]
  ]));
  const perfectPath = await writeJson("perfect-retrieval.json", perfect);
  const scored = run("evaluate.mjs", ["--results", perfectPath, "--k", "5"]);
  assert(scored.status === 0, "Perfect retrieval fixture failed: " + scored.stderr);
  const metrics = JSON.parse(scored.stdout);
  assert(metrics.macro.recall_at_k === 1 && metrics.macro.mrr === 1 && metrics.macro.ndcg_at_k === 1,
    "Perfect ranking must score 1.0 for all retrieval metrics.");

  const unknown = structuredClone(perfect);
  unknown.R001 = ["NOT_A_MEMORY_ID"];
  const unknownPath = await writeJson("unknown-memory.json", unknown);
  const rejectedUnknown = run("evaluate.mjs", ["--results", unknownPath]);
  assert(rejectedUnknown.status !== 0, "Unknown memory IDs must be rejected.");

  const mutationPass = Object.fromEntries(dataset.mutation_scenarios.map(item => [
    item.id,
    { retrieved_memory_ids: [...(item.must_retrieve || [])], answer: "Bu bilgi kayıtlı değil." }
  ]));
  const mutationPassPath = await writeJson("mutation-pass.json", mutationPass);
  const passed = run("evaluate_mutations.mjs", ["--results", mutationPassPath]);
  assert(passed.status === 0, "Valid mutation fixture failed: " + passed.stderr);

  const mutationUnknown = structuredClone(mutationPass);
  mutationUnknown.U001.retrieved_memory_ids.push("NOT_A_MUTATION_MEMORY_ID");
  const mutationUnknownPath = await writeJson("mutation-unknown-memory.json", mutationUnknown);
  const rejectedMutationUnknown = run("evaluate_mutations.mjs", ["--results", mutationUnknownPath]);
  assert(rejectedMutationUnknown.status !== 0, "Unknown mutation memory IDs must be rejected.");

  const mutationDuplicate = structuredClone(mutationPass);
  mutationDuplicate.U001.retrieved_memory_ids.push(mutationDuplicate.U001.retrieved_memory_ids[0]);
  const mutationDuplicatePath = await writeJson("mutation-duplicate-memory.json", mutationDuplicate);
  const rejectedMutationDuplicate = run("evaluate_mutations.mjs", ["--results", mutationDuplicatePath]);
  assert(rejectedMutationDuplicate.status !== 0, "Duplicate mutation memory IDs must be rejected.");

  const mutationLeak = structuredClone(mutationPass);
  const deletionCase = dataset.mutation_scenarios.find(item => item.must_not_reveal?.length);
  mutationLeak[deletionCase.id].answer += " " + deletionCase.must_not_reveal[0];
  const mutationLeakPath = await writeJson("mutation-leak.json", mutationLeak);
  const rejectedLeak = run("evaluate_mutations.mjs", ["--results", mutationLeakPath]);
  assert(rejectedLeak.status !== 0, "Deleted sentinel content must fail the mutation gate.");

  console.log(JSON.stringify({
    passed: true,
    checks: [
      "dataset invariants",
      "perfect ranking metric sanity",
      "unknown memory ID rejection",
      "valid update/delete mutation fixture",
      "deleted-content leakage rejection",
      "unknown mutation memory ID rejection",
      "duplicate mutation memory ID rejection"
    ]
  }, null, 2));
} finally {
  await rm(temp, { recursive: true, force: true });
}
