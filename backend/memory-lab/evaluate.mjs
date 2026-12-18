import { readFile } from "node:fs/promises";

function arg(name, fallback = undefined) {
  const index = process.argv.indexOf(name);
  return index >= 0 ? process.argv[index + 1] : fallback;
}

function dcg(relevances) {
  return relevances.reduce((sum, rel, index) =>
    sum + (rel ? 1 / Math.log2(index + 2) : 0), 0);
}

function scoreCase(relevantIds, rankedIds, k) {
  const relevant = new Set(relevantIds);
  const topK = rankedIds.slice(0, k);
  const hits = topK.filter(id => relevant.has(id)).length;
  const firstRelevant = rankedIds.findIndex(id => relevant.has(id));
  const gains = topK.map(id => relevant.has(id) ? 1 : 0);
  const idealCount = Math.min(relevant.size, k);
  const ideal = dcg(Array.from({ length: idealCount }, () => 1));
  return {
    recallAtK: relevant.size ? hits / relevant.size : 1,
    reciprocalRank: firstRelevant >= 0 ? 1 / (firstRelevant + 1) : 0,
    ndcgAtK: ideal ? dcg(gains) / ideal : 1
  };
}

const datasetPath = new URL("./dataset.tr.json", import.meta.url);
const dataset = JSON.parse(await readFile(datasetPath, "utf8"));
const resultsPath = arg("--results");
const k = Number(arg("--k", "5"));
if (!resultsPath) {
  console.error("Usage: node evaluate.mjs --results results.json [--k 5]");
  process.exit(2);
}
if (!Number.isInteger(k) || k < 1) throw new Error("--k pozitif tam sayı olmalı.");

const results = JSON.parse(await readFile(resultsPath, "utf8"));
const cases = dataset.retrieval_cases;
const expectedIds = new Set(cases.map(item => item.id));
const suppliedIds = Object.keys(results);
const unknown = suppliedIds.filter(id => !expectedIds.has(id));
const missing = [...expectedIds].filter(id => !Object.hasOwn(results, id));
if (unknown.length || missing.length) {
  throw new Error("Case eşleşmesi hatalı. Eksik: " + missing.join(", ") + "; bilinmeyen: " + unknown.join(", "));
}

const perCase = cases.map(item => {
  const ranked = results[item.id];
  if (!Array.isArray(ranked) || ranked.some(id => typeof id !== "string")) {
    throw new Error(item.id + " için ranked_memory_ids string dizisi olmalı.");
  }
  if (new Set(ranked).size !== ranked.length) {
    throw new Error(item.id + " sonuçlarında yinelenen memory ID var.");
  }
  const knownMemoryIds = new Set(dataset.memory_facts.map(fact => fact.id));
  const unknownMemoryIds = ranked.filter(id => !knownMemoryIds.has(id));
  if (unknownMemoryIds.length) {
    throw new Error(item.id + " bilinmeyen memory ID içeriyor: " + unknownMemoryIds.join(", "));
  }
  return { id: item.id, category: item.category, ...scoreCase(item.relevant_memory_ids, ranked, k) };
});

const mean = key => perCase.reduce((sum, item) => sum + item[key], 0) / perCase.length;
const report = {
  dataset_version: dataset.version,
  case_count: perCase.length,
  k,
  macro: {
    recall_at_k: Number(mean("recallAtK").toFixed(4)),
    mrr: Number(mean("reciprocalRank").toFixed(4)),
    ndcg_at_k: Number(mean("ndcgAtK").toFixed(4))
  },
  by_category: Object.fromEntries([...new Set(perCase.map(item => item.category))].sort().map(category => {
    const group = perCase.filter(item => item.category === category);
    return [category, {
      count: group.length,
      recall_at_k: Number((group.reduce((s, x) => s + x.recallAtK, 0) / group.length).toFixed(4)),
      mrr: Number((group.reduce((s, x) => s + x.reciprocalRank, 0) / group.length).toFixed(4)),
      ndcg_at_k: Number((group.reduce((s, x) => s + x.ndcgAtK, 0) / group.length).toFixed(4))
    }];
  })),
  cases: perCase
};
console.log(JSON.stringify(report, null, 2));
