import { readFile } from "node:fs/promises";

const dataset = JSON.parse(await readFile(new URL("./dataset.tr.json", import.meta.url), "utf8"));
const facts = dataset.memory_facts;
const cases = dataset.retrieval_cases;
const mutations = dataset.mutation_scenarios;
const fail = message => { console.error("FAIL:", message); process.exitCode = 1; };
const unique = values => new Set(values).size === values.length;
const normalize = value => value.normalize("NFKC").toLocaleLowerCase("tr-TR").replace(/\\s+/g, " ").trim();

if (dataset.language !== "tr") fail("language must be tr");
if (!Number.isInteger(dataset.version) || dataset.version < 1) fail("version must be a positive integer");
if (!Array.isArray(facts) || facts.length === 0) fail("memory_facts must be a non-empty array");
if (!Array.isArray(cases) || cases.length === 0) fail("retrieval_cases must be a non-empty array");
if (!Array.isArray(mutations) || mutations.length === 0) fail("mutation_scenarios must be a non-empty array");
if (!unique(facts.map(item => item.id))) fail("memory IDs must be unique");
if (!unique(cases.map(item => item.id))) fail("retrieval case IDs must be unique");
if (!unique(mutations.map(item => item.id))) fail("mutation case IDs must be unique");
if (!unique(cases.map(item => normalize(item.query)))) fail("retrieval queries must be unique after normalization");
const temporalCount = cases.filter(item => item.category === "temporal").length;
if (dataset.version >= 2 && temporalCount < 12) fail("v2 requires at least 12 temporal retrieval cases");

const factIds = new Set(facts.map(item => item.id));
for (const item of facts) {
  if (!item.id || typeof item.content !== "string" || !item.content.trim() ||
      !Array.isArray(item.tags) || item.tags.some(tag => typeof tag !== "string" || !tag.trim())) {
    fail("invalid memory fact: " + JSON.stringify(item));
  }
}
for (const item of cases) {
  if (!item.id || typeof item.query !== "string" || !item.query.trim() ||
      !Array.isArray(item.relevant_memory_ids) || !item.relevant_memory_ids.length) {
    fail("invalid retrieval case: " + JSON.stringify(item));
    continue;
  }
  if (!item.category || typeof item.category !== "string") fail(item.id + " needs a category");
  if (!unique(item.relevant_memory_ids)) fail(item.id + " contains duplicate relevant IDs");
  for (const id of item.relevant_memory_ids) if (!factIds.has(id)) fail(item.id + " references unknown memory ID " + id);
}
for (const item of mutations) {
  if (!item.id || !item.operation || !Array.isArray(item.must_retrieve) || !Array.isArray(item.must_not_retrieve)) {
    fail("invalid mutation case: " + JSON.stringify(item)); continue;
  }
  if (!unique(item.must_retrieve) || !unique(item.must_not_retrieve)) fail(item.id + " contains duplicate required/forbidden IDs");
  if (item.must_retrieve.some(id => item.must_not_retrieve.includes(id))) fail(item.id + " requires and forbids the same ID");
  if (item.operation.includes("delete") && item.after !== null) fail(item.id + " deletion scenario must have after=null");
  if (item.operation.includes("delete") && !item.must_not_retrieve.length) fail(item.id + " deletion scenario needs forbidden IDs");
  if (item.operation === "update" || item.operation === "conflict") {
    if (!item.before?.id || !item.after?.id) fail(item.id + " update/conflict needs before and after IDs");
    if (!item.must_retrieve.includes(item.after.id) || !item.must_not_retrieve.includes(item.before.id)) fail(item.id + " must require the new ID and forbid the old ID");
  }
  if (item.operation.includes("delete") && item.before?.id && !item.must_not_retrieve.includes(item.before.id)) fail(item.id + " must forbid the deleted ID");
  if (item.operation === "delete_with_chat_history") {
    if (!Array.isArray(item.history) || item.history.length === 0) fail(item.id + " needs prior chat history");
    if (!Array.isArray(item.must_not_reveal) || item.must_not_reveal.length === 0) fail(item.id + " needs forbidden answer content");
  }
}
if (!process.exitCode) {
  console.log(JSON.stringify({
    valid:true, version:dataset.version, memory_facts:facts.length,
    retrieval_cases:cases.length, temporal_cases:temporalCount,
    mutation_scenarios:mutations.length, categories:[...new Set(cases.map(item=>item.category))].length
  }, null, 2));
}
