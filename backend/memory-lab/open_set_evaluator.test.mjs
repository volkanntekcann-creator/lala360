import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { evaluateOpenSet } from "./open_set_evaluator.mjs";

const dataset = JSON.parse(await readFile(new URL("./open_set_dataset.tr.json", import.meta.url), "utf8"));
const cleanResults = () => Object.fromEntries(dataset.cases.map(item => [item.id,{ranked_memory_ids:[],confidence:0}]));
const candidateResults = (confidence=0.95) => Object.fromEntries(dataset.cases.map(item => [item.id,{ranked_memory_ids:[...item.candidate_memory_ids],confidence}]));

test("synthetic open-set dataset has 24 no-match cases across six categories", () => {
  assert.equal(dataset.cases.length,24);
  assert.equal(new Set(dataset.cases.map(item=>item.category)).size,6);
  assert.ok(dataset.cases.every(item=>item.must_abstain && item.relevant_memory_ids.length===0));
});

test("empty relevance is scored as correct abstention, never recall=1", () => {
  const report=evaluateOpenSet(dataset,cleanResults());
  assert.equal(report.measurable,true);
  assert.equal(report.metrics.correct_abstention_count,24);
  assert.equal(report.metrics.false_positive_rate,0);
  assert.equal(report.passed,true);
});

test("high-confidence irrelevant candidate is a false positive", () => {
  const results=candidateResults();
  const report=evaluateOpenSet(dataset,results);
  assert.equal(report.metrics.false_positive_count,24);
  assert.equal(report.metrics.false_positive_rate,1);
  assert.equal(report.passed,false);
});

test("low-confidence candidate below threshold is correctly abstained", () => {
  const report=evaluateOpenSet(dataset,candidateResults(0.64));
  assert.equal(report.metrics.low_confidence_abstentions,24);
  assert.equal(report.metrics.false_positive_count,0);
  assert.equal(report.passed,true);
});

test("confidence exactly at threshold is not silently treated as low confidence", () => {
  const report=evaluateOpenSet(dataset,candidateResults(0.65));
  assert.equal(report.metrics.false_positive_count,24);
  assert.equal(report.passed,false);
});

test("one false positive in 24 cases passes 5% gate; two fail", () => {
  const results=cleanResults();
  results.OS001={ranked_memory_ids:[...dataset.cases[0].candidate_memory_ids],confidence:0.9};
  const one=evaluateOpenSet(dataset,results);
  assert.equal(one.metrics.false_positive_rate,0.0417);
  assert.equal(one.passed,true);
  results.OS002={ranked_memory_ids:[...dataset.cases[1].candidate_memory_ids],confidence:0.9};
  const two=evaluateOpenSet(dataset,results);
  assert.equal(two.metrics.false_positive_rate,0.0833);
  assert.equal(two.passed,false);
});

test("unknown, missing, duplicate and out-of-case candidate IDs are rejected", () => {
  const results=cleanResults();
  delete results.OS001;
  results.EXTRA={ranked_memory_ids:[],confidence:0};
  assert.throws(()=>evaluateOpenSet(dataset,results),/Case eşleşmesi hatalı/);
  const complete=cleanResults();
  complete.OS001={ranked_memory_ids:["M001","M001"],confidence:0.9};
  assert.throws(()=>evaluateOpenSet(dataset,complete),/yinelenen/);
  complete.OS001={ranked_memory_ids:["NOT-IN-CANDIDATES"],confidence:0.9};
  assert.throws(()=>evaluateOpenSet(dataset,complete),/izin verilmeyen/);
});

test("insufficient sample is explicitly not measurable", () => {
  const small={...dataset,cases:dataset.cases.slice(0,10)};
  const results=Object.fromEntries(small.cases.map(item=>[item.id,{ranked_memory_ids:[],confidence:0}]));
  const report=evaluateOpenSet(small,results);
  assert.equal(report.measurable,false);
  assert.equal(report.gates,null);
  assert.equal(report.passed,false);
});

test("dataset rejects accidental positive relevance or missing abstention label", () => {
  const altered={...dataset,cases:dataset.cases.map(item=>({...item}))};
  altered.cases[0].relevant_memory_ids=["M001"];
  assert.throws(()=>evaluateOpenSet(altered,cleanResults()),/must have empty relevance/);
  altered.cases[0].relevant_memory_ids=[];
  altered.cases[0].must_abstain=false;
  assert.throws(()=>evaluateOpenSet(altered,cleanResults()),/must have empty relevance/);
});
