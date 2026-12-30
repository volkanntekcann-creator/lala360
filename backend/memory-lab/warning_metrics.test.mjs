import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { evaluateWarningMetrics } from "./warning_metrics.mjs";

const syntheticDataset = () => ({
  version: 1,
  cases: [
    ...Array.from({ length: 20 }, (_, i) => ({
      id: `POS${String(i + 1).padStart(2, "0")}`,
      expected: { action: "warn" }
    })),
    ...Array.from({ length: 40 }, (_, i) => ({
      id: `NEG${String(i + 1).padStart(2, "0")}`,
      expected: { action: "none" }
    }))
  ]
});

const tracesFor = (dataset, { tp = 20, fp = 0 } = {}) => {
  let positiveIndex = 0, negativeIndex = 0;
  return Object.fromEntries(dataset.cases.map(item => {
    if (item.expected.action === "warn") {
      positiveIndex++;
      return [item.id, { action: positiveIndex <= tp ? "warn" : "none" }];
    }
    negativeIndex++;
    return [item.id, { action: negativeIndex <= fp ? "warn" : "none" }];
  }));
};

test("warning gates pass at 90% precision/recall and 5% false-warning rate", () => {
  const dataset = syntheticDataset();
  const traces = tracesFor(dataset, { tp: 18, fp: 2 });
  const report = evaluateWarningMetrics(dataset, traces);

  assert.equal(report.measurable, true);
  assert.equal(report.metrics.warning_accuracy, 0.9333);
  assert.equal(report.metrics.warning_precision, 0.9);
  assert.equal(report.metrics.warning_recall, 0.9);
  assert.equal(report.metrics.false_warning_rate, 0.05);
  assert.equal(report.passed, true);
});

test("warning gates fail when false-warning rate exceeds 5%", () => {
  const dataset = syntheticDataset();
  const report = evaluateWarningMetrics(dataset, tracesFor(dataset, { tp: 20, fp: 3 }));

  assert.equal(report.metrics.false_warning_rate, 0.075);
  assert.equal(report.gates.false_warning_rate, false);
  assert.equal(report.gates.warning_precision, false);
  assert.equal(report.passed, false);
});

test("current 40-case behavior eval is not enough to claim warning accuracy", async () => {
  const dataset = JSON.parse(await readFile(new URL("../../lab/eval/cases.json", import.meta.url), "utf8"));
  const traces = Object.fromEntries(dataset.cases.map(item => [item.id, { action: item.expected.action }]));
  const report = evaluateWarningMetrics(dataset, traces);

  assert.equal(report.metrics.sample_positive, 2);
  assert.equal(report.metrics.sample_negative, 38);
  assert.equal(report.measurable, false);
  assert.equal(report.gates, null);
  assert.equal(report.passed, false);
});

test("warning evaluator rejects missing and unknown case IDs", () => {
  const dataset = syntheticDataset();
  const traces = tracesFor(dataset);
  delete traces.POS01;
  traces.EXTRA = { action: "warn" };
  assert.throws(() => evaluateWarningMetrics(dataset, traces), /Vaka eşleşmesi hatalı/);
});

test("warning evaluator rejects malformed observed actions", () => {
  const dataset = syntheticDataset();
  const traces = tracesFor(dataset);
  traces.POS01 = { action: null };
  assert.throws(() => evaluateWarningMetrics(dataset, traces), /observed action string/);
});
