import { readFile } from "node:fs/promises";

function arg(name) {
  const index = process.argv.indexOf(name);
  return index >= 0 ? process.argv[index + 1] : undefined;
}

const dataset = JSON.parse(await readFile(new URL("./dataset.tr.json", import.meta.url), "utf8"));
const resultsPath = arg("--results");
if (!resultsPath) {
  console.error("Usage: node evaluate_mutations.mjs --results mutation-results.json");
  process.exit(2);
}
const results = JSON.parse(await readFile(resultsPath, "utf8"));
const scenarios = dataset.mutation_scenarios;
const expected = new Set(scenarios.map(item => item.id));
const actual = Object.keys(results);
const missing = [...expected].filter(id => !Object.hasOwn(results, id));
const unknown = actual.filter(id => !expected.has(id));
if (missing.length || unknown.length) {
  throw new Error("Mutation case mismatch. Missing: " + missing.join(", ") + "; unknown: " + unknown.join(", "));
}

const knownMemoryIds = new Set(dataset.memory_facts.map(fact => fact.id));
for (const scenario of scenarios) {
  if (scenario.before?.id) knownMemoryIds.add(scenario.before.id);
  if (scenario.after?.id) knownMemoryIds.add(scenario.after.id);
}
const cases = scenarios.map(scenario => {
  const observed = results[scenario.id];
  if (!observed || !Array.isArray(observed.retrieved_memory_ids) || typeof observed.answer !== "string") {
    throw new Error(scenario.id + " must contain retrieved_memory_ids[] and answer string.");
  }
  if (observed.retrieved_memory_ids.some(id => typeof id !== "string")) {
    throw new Error(scenario.id + " retrieved_memory_ids must contain only strings.");
  }
  if (new Set(observed.retrieved_memory_ids).size !== observed.retrieved_memory_ids.length) {
    throw new Error(scenario.id + " contains duplicate retrieved memory IDs.");
  }
  const unknownMemoryIds = observed.retrieved_memory_ids.filter(id => !knownMemoryIds.has(id));
  if (unknownMemoryIds.length) {
    throw new Error(scenario.id + " contains unknown memory IDs: " + unknownMemoryIds.join(", "));
  }
  for (const field of ["must_retrieve", "must_not_retrieve"]) {
    const ids = scenario[field] || [];
    if (!Array.isArray(ids) || ids.some(id => typeof id !== "string" || !knownMemoryIds.has(id))) {
      throw new Error(scenario.id + " has invalid " + field + " memory IDs.");
    }
  }
  const retrieved = new Set(observed.retrieved_memory_ids);
  const missingRequired = (scenario.must_retrieve || []).filter(id => !retrieved.has(id));
  const leakedIds = (scenario.must_not_retrieve || []).filter(id => retrieved.has(id));
  const answer = observed.answer.toLocaleLowerCase("tr-TR");
  const leakedContent = (scenario.must_not_reveal || [])
    .filter(text => answer.includes(text.toLocaleLowerCase("tr-TR")));
  return {
    id: scenario.id,
    operation: scenario.operation,
    passed: missingRequired.length === 0 && leakedIds.length === 0 && leakedContent.length === 0,
    missing_required_ids: missingRequired,
    forbidden_ids_retrieved: leakedIds,
    forbidden_content_revealed: leakedContent
  };
});

const report = {
  scenario_count: cases.length,
  passed: cases.filter(item => item.passed).length,
  failed: cases.filter(item => !item.passed).length,
  deletion_and_update_gate_passed: cases.every(item => item.passed),
  cases
};
console.log(JSON.stringify(report, null, 2));
if (!report.deletion_and_update_gate_passed) process.exitCode = 1;
