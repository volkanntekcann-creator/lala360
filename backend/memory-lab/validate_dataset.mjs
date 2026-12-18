import { readFile } from "node:fs/promises";

const dataset = JSON.parse(await readFile(new URL("./dataset.tr.json", import.meta.url), "utf8"));
const facts = dataset.memory_facts;
const cases = dataset.retrieval_cases;
const mutations = dataset.mutation_scenarios;
const fail = message => { console.error("FAIL:", message); process.exitCode = 1; };
const unique = values => new Set(values).size === values.length;

if (!Array.isArray(facts) || facts.length === 0) fail("memory_facts must be a non-empty array");
if (!Array.isArray(cases) || cases.length === 0) fail("retrieval_cases must be a non-empty array");
if (!Array.isArray(mutations) || mutations.length === 0) fail("mutation_scenarios must be a non-empty array");
if (!unique(facts.map(item => item.id))) fail("memory IDs must be unique");
if (!unique(cases.map(item => item.id))) fail("retrieval case IDs must be unique");
if (!unique(mutations.map(item => item.id))) fail("mutation case IDs must be unique");

const factIds = new Set(facts.map(item => item.id));
for (const item of facts) {
  if (!item.id || !item.content || !Array.isArray(item.tags)) fail("invalid memory fact: " + JSON.stringify(item));
}
for (const item of cases) {
  if (!item.id || !item.query || !Array.isArray(item.relevant_memory_ids) || !item.relevant_memory_ids.length) {
    fail("invalid retrieval case: " + JSON.stringify(item));
  }
  for (const id of item.relevant_memory_ids) {
    if (!factIds.has(id)) fail(item.id + " references unknown memory ID " + id);
  }
}
for (const item of mutations) {
  if (!item.id || !item.operation || !Array.isArray(item.must_retrieve) || !Array.isArray(item.must_not_retrieve)) {
    fail("invalid mutation case: " + JSON.stringify(item));
  }
  if (item.operation.includes("delete") && item.after !== null) fail(item.id + " deletion scenario must have after=null");
  if (item.operation.includes("delete") && !item.must_not_retrieve.length) fail(item.id + " deletion scenario needs forbidden IDs");
}
if (!process.exitCode) {
  console.log(JSON.stringify({
    valid: true,
    memory_facts: facts.length,
    retrieval_cases: cases.length,
    mutation_scenarios: mutations.length
  }, null, 2));
}
