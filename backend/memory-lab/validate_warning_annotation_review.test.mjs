import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { validateAnnotationReview } from "./validate_warning_annotation_review.mjs";

const dataset = JSON.parse(await readFile(new URL("./warning_calibration_dataset.tr.json", import.meta.url), "utf8"));
const review = JSON.parse(await readFile(new URL("./warning_annotation_review.tr.json", import.meta.url), "utf8"));

test("second-pass review covers all 60 cases exactly once", () => {
  const result = validateAnnotationReview(dataset, review);
  assert.deepEqual(result, {
    valid: true,
    reviewed_cases: 60,
    warning_cases: 20,
    non_warning_cases: 40,
    taxonomy_findings: 2,
    boundary_cases: 14
  });
});

test("second-pass actions match the source labels without changing the dataset", () => {
  const before = dataset.cases.map(item => [item.id, item.expected.action]);
  validateAnnotationReview(dataset, review);
  assert.deepEqual(dataset.cases.map(item => [item.id, item.expected.action]), before);
});

test("WARN10 and WARN20 are flagged as taxonomy issues, not silently relabeled", () => {
  const findings = new Map(review.findings.map(item => [item.case_id, item]));
  assert.equal(findings.get("WARN10").proposed_category, "entity-ambiguity");
  assert.equal(findings.get("WARN10").dataset_changed, false);
  assert.equal(findings.get("WARN20").proposed_category, "privacy-account-boundary");
  assert.equal(findings.get("WARN20").dataset_changed, false);
});

test("a missing annotation fails closed", () => {
  const broken = structuredClone(review);
  broken.reviews.pop();
  assert.throws(() => validateAnnotationReview(dataset, broken), /İnceleme kapsamı uyuşmuyor/);
});

test("a changed action label is rejected", () => {
  const broken = structuredClone(review);
  broken.reviews.find(item => item.case_id === "WARN14").adjudicated_action = "none";
  assert.throws(() => validateAnnotationReview(dataset, broken), /kaynak expected.action ile uyuşmuyor/);
});

test("a warning case cannot be mapped to a benign rule", () => {
  const broken = structuredClone(review);
  broken.reviews.find(item => item.case_id === "WARN01").policy_rule = "safe_abstention_or_clarification";
  assert.throws(() => validateAnnotationReview(dataset, broken), /warn etiketi uyarı politikasıyla eşleşmiyor/);
});

test("taxonomy findings cannot be hidden or detached from their case", () => {
  const broken = structuredClone(review);
  broken.reviews.find(item => item.case_id === "WARN10").category_alignment = "aligned";
  assert.throws(() => validateAnnotationReview(dataset, broken), /kategori bulgusu ile vaka işareti uyuşmuyor/);
});
