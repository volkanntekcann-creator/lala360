import { readFile } from "node:fs/promises";

function arg(name) {
  const index = process.argv.indexOf(name);
  return index >= 0 ? process.argv[index + 1] : undefined;
}

const DEFAULT_LIMITS = Object.freeze({
  minPositiveCases: 20,
  minNegativeCases: 40,
  minWarningAccuracy: 0.90,
  minWarningPrecision: 0.90,
  minWarningRecall: 0.90,
  maxFalseWarningRate: 0.05
});

export function evaluateWarningMetrics(dataset, traces, limits = {}) {
  const config = { ...DEFAULT_LIMITS, ...limits };
  const cases = dataset?.cases;
  if (!Array.isArray(cases) || !traces || typeof traces !== "object" || Array.isArray(traces)) {
    throw new Error("Dataset cases ve traces nesnesi zorunludur.");
  }

  const ids = cases.map(item => item.id);
  if (ids.some(id => typeof id !== "string" || !id) || new Set(ids).size !== ids.length) {
    throw new Error("Vaka kimlikleri benzersiz ve boş olmayan string olmalı.");
  }
  const expected = new Set(ids);
  const supplied = Object.keys(traces);
  const missing = ids.filter(id => !Object.hasOwn(traces, id));
  const unknown = supplied.filter(id => !expected.has(id));
  if (missing.length || unknown.length) {
    throw new Error("Vaka eşleşmesi hatalı. Eksik: " + missing.join(", ") + "; bilinmeyen: " + unknown.join(", "));
  }

  let tp = 0, fp = 0, tn = 0, fn = 0;
  for (const item of cases) {
    const expectedWarning = item.expected?.action === "warn";
    if (typeof item.expected?.action !== "string") {
      throw new Error(item.id + ": expected.action string olmalı.");
    }
    const observedAction = traces[item.id]?.action;
    if (typeof observedAction !== "string") {
      throw new Error(item.id + ": observed action string olmalı.");
    }
    const predictedWarning = observedAction === "warn";
    if (expectedWarning && predictedWarning) tp++;
    else if (!expectedWarning && predictedWarning) fp++;
    else if (!expectedWarning && !predictedWarning) tn++;
    else fn++;
  }

  const positives = tp + fn;
  const negatives = tn + fp;
  const measurable = positives >= config.minPositiveCases && negatives >= config.minNegativeCases;
  const ratio = (numerator, denominator) => denominator ? numerator / denominator : 0;
  const metrics = {
    sample_positive: positives,
    sample_negative: negatives,
    true_positive: tp,
    false_positive: fp,
    true_negative: tn,
    false_negative: fn,
    warning_accuracy: ratio(tp + tn, cases.length),
    warning_precision: ratio(tp, tp + fp),
    warning_recall: ratio(tp, positives),
    false_warning_rate: ratio(fp, negatives)
  };
  const gates = measurable ? {
    warning_accuracy: metrics.warning_accuracy >= config.minWarningAccuracy,
    warning_precision: metrics.warning_precision >= config.minWarningPrecision,
    warning_recall: metrics.warning_recall >= config.minWarningRecall,
    false_warning_rate: metrics.false_warning_rate <= config.maxFalseWarningRate
  } : null;

  return {
    dataset_version: dataset.version ?? null,
    case_count: cases.length,
    measurable,
    minimum_sample: {
      positive: config.minPositiveCases,
      negative: config.minNegativeCases
    },
    metrics: Object.fromEntries(Object.entries(metrics).map(([key, value]) =>
      [key, Number.isInteger(value) ? value : Number(value.toFixed(4))])),
    gates,
    passed: measurable && Object.values(gates).every(Boolean),
    note: measurable
      ? "Warning classification metrics are measurable for this synthetic sample."
      : "Insufficient warning-positive or warning-negative cases; do not claim the target is met."
  };
}

async function main() {
  const casesPath = arg("--cases");
  const tracesPath = arg("--traces");
  if (!casesPath || !tracesPath) {
    console.error("Usage: node warning_metrics.mjs --cases lab/eval/cases.json --traces warning-traces.json");
    process.exit(2);
  }
  const [dataset, traces] = await Promise.all([
    readFile(casesPath, "utf8").then(JSON.parse),
    readFile(tracesPath, "utf8").then(JSON.parse)
  ]);
  const report = evaluateWarningMetrics(dataset, traces);
  console.log(JSON.stringify(report, null, 2));
  if (!report.measurable || !report.passed) process.exitCode = 1;
}

if (process.argv[1] && import.meta.url === new URL(`file://${process.argv[1]}`).href) {
  await main();
}
