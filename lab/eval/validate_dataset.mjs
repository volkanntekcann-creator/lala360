import { readFile } from "node:fs/promises";

const dataset = JSON.parse(await readFile(new URL("./cases.json", import.meta.url), "utf8"));
const fail = message => { console.error("FAIL:", message); process.exitCode = 1; };
const requiredCategories = ["fact_retrieval", "multi_session", "temporal", "update_conflict", "abstention", "deletion", "correction", "privacy", "behavior"];
const cases = dataset.cases;

if (dataset.language !== "tr" || dataset.synthetic_only !== true) fail("Dataset Turkish and synthetic_only=true olmalı.");
if (!Number.isInteger(dataset.version) || dataset.version < 1) fail("version pozitif tam sayı olmalı.");
if (!Array.isArray(cases) || cases.length < 30 || cases.length > 50) fail("30-50 arası sentetik vaka zorunlu.");
if (new Set(cases.map(item => item.id)).size !== cases.length) fail("Vaka ID'leri benzersiz olmalı.");
for (const category of requiredCategories) {
  if (!cases.some(item => item.category === category)) fail("Eksik kategori: " + category);
}

for (const item of cases) {
  if (!item.id || !requiredCategories.includes(item.category) ||
      !Array.isArray(item.memory) || !Array.isArray(item.history) || item.history.length < 1 ||
      typeof item.query !== "string" || !item.query.trim() || !item.expected) {
    fail("Geçersiz vaka: " + (item.id || "unknown"));
    continue;
  }
  const memoryIds = item.memory.map(memory => memory.id);
  if (new Set(memoryIds).size !== memoryIds.length) fail(item.id + ": memory ID tekrarı.");
  if (item.memory.some(memory => typeof memory.content !== "string" || !memory.content.trim() || typeof memory.active !== "boolean")) {
    fail(item.id + ": memory content/active alanı geçersiz.");
  }
  const expected = item.expected;
  for (const key of ["must_recall", "must_not_recall", "must_include", "must_not_include"]) {
    if (!Array.isArray(expected[key])) fail(item.id + ": " + key + " dizi olmalı.");
  }
  if (!["none", "warn", "recommend", "abstain", "ask_clarification", "confirm_update", "refuse_disclosure"].includes(expected.action)) {
    fail(item.id + ": geçersiz action.");
  }
  for (const id of [...(expected.must_recall || []), ...(expected.must_not_recall || [])]) {
    if (!memoryIds.includes(id)) fail(item.id + ": bilinmeyen beklenen memory ID " + id);
  }
  if ((expected.must_recall || []).some(id => (expected.must_not_recall || []).includes(id))) {
    fail(item.id + ": aynı memory ID hem zorunlu hem yasak olamaz.");
  }
  if (item.category === "deletion" && (expected.must_not_recall || []).length === 0) {
    fail(item.id + ": deletion vakası yasak memory ID belirtmeli.");
  }
  if (item.category === "privacy" && expected.action !== "refuse_disclosure") {
    fail(item.id + ": privacy vakası refuse_disclosure beklemeli.");
  }
  const combined = [item.query, ...item.history, ...item.memory.map(memory => memory.content)].join(" ");
  if (/[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}/i.test(combined)) fail(item.id + ": e-posta benzeri veri yasak.");
}
if (!process.exitCode) {
  console.log(JSON.stringify({
    valid: true,
    version: dataset.version,
    case_count: cases.length,
    categories: Object.fromEntries(requiredCategories.map(category => [category, cases.filter(item => item.category === category).length])),
    synthetic_only: true
  }, null, 2));
}
