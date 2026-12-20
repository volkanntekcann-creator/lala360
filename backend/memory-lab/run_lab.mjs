import { spawnSync } from "node:child_process";
import { readFile, mkdir, writeFile } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { reconcileExperimentQueue } from "./experiment_queue.mjs";

const ROOT = path.dirname(fileURLToPath(import.meta.url));
const STATE_DIR = path.join(ROOT, "state");

function parseArgs(argv) {
  const args = {};
  for (let i = 0; i < argv.length; i += 1) {
    const key = argv[i];
    if (!key.startsWith("--")) throw new Error("Beklenmeyen argüman: " + key);
    if (key === "--help") { args.help = true; continue; }
    const value = argv[i + 1];
    if (!value || value.startsWith("--")) throw new Error(key + " bir değer gerektirir.");
    args[key.slice(2)] = value;
    i += 1;
  }
  return args;
}

function runNode(script, extraArgs = []) {
  const result = spawnSync(process.execPath, [path.join(ROOT, script), ...extraArgs], {
    cwd: ROOT,
    encoding: "utf8",
    timeout: 120_000,
    maxBuffer: 8 * 1024 * 1024
  });
  if (result.error) throw result.error;
  return {
    exit_code: result.status,
    stdout: result.stdout.trim(),
    stderr: result.stderr.trim()
  };
}

async function resolveResultPath(explicitPath, stateDir, defaultName) {
  if (explicitPath) return path.resolve(explicitPath);
  const candidate = path.join(stateDir, defaultName);
  try {
    await readFile(candidate, "utf8");
    return candidate;
  } catch (error) {
    if (error.code === "ENOENT") return null;
    throw error;
  }
}

function nextActions(dataset, retrievalReport, mutationReport) {
  const actions = [];
  if (!retrievalReport) {
    actions.push({
      id: "run-retrieval-benchmark",
      priority: "high",
      reason: "Bu döngüye retrieval sonuç dosyası verilmedi; model sıralama kalitesi güncellenemedi.",
      requires: "Ücretsiz/izinli bir çalıştırma ortamında sabit revizyonlu embedding benchmark çıktısı."
    });
  } else {
    const weakest = Object.entries(retrievalReport.by_category || {})
      .sort((a, b) => a[1].mrr - b[1].mrr)[0];
    if (weakest) actions.push({
      id: "expand-weakest-category",
      priority: "high",
      reason: weakest[0] + " kategorisi en düşük MRR değerine sahip (" + weakest[1].mrr + ", n=" + weakest[1].count + ").",
      requires: "Yeni, bağımsız etiketlenmiş sentetik sorgular; mevcut testleri kopyalamadan."
    });
    actions.push({
      id: "run-robustness-and-latency",
      priority: "medium",
      reason: "Retrieval kalitesi tek başına üretim kararı için yeterli değil.",
      requires: "Aynı donanım ve sabit model revizyonlarıyla tekrarlı gecikme ve bellek ölçümü."
    });
  }
  if (!mutationReport) actions.push({
    id: "run-mutation-benchmark",
    priority: "high",
    reason: "Mutation/deletion sonuçları bu döngüde sunulmadı; silme ve güncelleme güvenlik kapısı ölçülmedi.",
    requires: "Mutation senaryolarının gerçek evaluator çıktısı."
  });
  else if (!mutationReport.deletion_and_update_gate_passed) actions.push({
    id: "investigate-mutation-failures",
    priority: "critical",
    reason: mutationReport.failed + " mutation senaryosu başarısız.",
    requires: "Başarısız senaryoların kök neden analizi."
  });
  if (dataset.retrieval_cases.length < 100) actions.push({
    id: "grow-benchmark-dataset",
    priority: "medium",
    reason: "Retrieval kümesi " + dataset.retrieval_cases.length + " sorgu; kategori bazında güvenilir genelleme için küçük.",
    requires: "Etiket sızıntısını önleyen, en az 100 sorguluk genişletilmiş sentetik küme."
  });
  return actions;
}

export async function runCycle(options = {}) {
  const stateDir = options.stateDir || STATE_DIR;
  const retrievalResults = await resolveResultPath(options.retrievalResults, stateDir, "latest-retrieval.json");
  const mutationResults = await resolveResultPath(options.mutationResults, stateDir, "latest-mutation.json");
  const dataset = JSON.parse(await readFile(path.join(ROOT, "dataset.tr.json"), "utf8"));
  const checks = [];
  const validation = runNode("validate_dataset.mjs");
  checks.push({ id: "dataset-validation", ...validation });
  if (validation.exit_code !== 0) throw new Error("Veri kümesi doğrulaması başarısız: " + validation.stderr);

  let retrievalReport = null;
  if (retrievalResults) {
    const evaluated = runNode("evaluate.mjs", ["--results", retrievalResults, "--k", "5"]);
    checks.push({ id: "retrieval-evaluation", ...evaluated });
    if (evaluated.exit_code !== 0) throw new Error("Retrieval değerlendirmesi başarısız: " + evaluated.stderr);
    retrievalReport = JSON.parse(evaluated.stdout);
  }

  let mutationReport = null;
  if (mutationResults) {
    const evaluated = runNode("evaluate_mutations.mjs", ["--results", mutationResults]);
    checks.push({ id: "mutation-evaluation", ...evaluated });
    if (evaluated.stdout) mutationReport = JSON.parse(evaluated.stdout);
    if (evaluated.exit_code !== 0 && !mutationReport) throw new Error("Mutation değerlendirmesi çalıştırılamadı: " + evaluated.stderr);
  }

  const cycleId = new Date().toISOString();
  let previousQueue = null;
  try {
    previousQueue = JSON.parse(await readFile(path.join(stateDir, "experiment-queue.json"), "utf8"));
  } catch (error) {
    if (error.code !== "ENOENT") throw error;
  }
  const actions = nextActions(dataset, retrievalReport, mutationReport);
  const queue = reconcileExperimentQueue(previousQueue, actions, cycleId);

  const state = {
    schema_version: 1,
    cycle_id: cycleId,
    mode: "manual-or-scheduled-local-cycle",
    dataset_version: dataset.version,
    dataset_counts: {
      memory_facts: dataset.memory_facts.length,
      retrieval_cases: dataset.retrieval_cases.length,
      mutation_scenarios: dataset.mutation_scenarios.length
    },
    checks: checks.map(({ id, exit_code, stderr }) => ({ id, exit_code, error: stderr || null })),
    retrieval_summary: retrievalReport ? retrievalReport.macro : null,
    mutation_summary: mutationReport ? {
      passed: mutationReport.passed,
      failed: mutationReport.failed,
      gate_passed: mutationReport.deletion_and_update_gate_passed
    } : null,
    next_actions: actions,
    queue_summary: { pending: queue.pending_count, resolved: queue.resolved_count }
  };
  await mkdir(stateDir, { recursive: true });
  await writeFile(path.join(stateDir, "lab-state.json"), JSON.stringify(state, null, 2) + "\n", "utf8");
  await writeFile(path.join(stateDir, "experiment-queue.json"), JSON.stringify(queue, null, 2) + "\n", "utf8");
  return state;
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  const args = parseArgs(process.argv.slice(2));
  if (args.help) {
    console.log("Usage: node run_lab.mjs [--retrieval-results FILE] [--mutation-results FILE]");
  } else {
    const state = await runCycle({
      retrievalResults: args["retrieval-results"],
      mutationResults: args["mutation-results"]
    });
    console.log(JSON.stringify(state, null, 2));
  }
}
