import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";

const dataset = JSON.parse(await readFile(new URL("./warning_calibration_dataset.tr.json", import.meta.url), "utf8"));
const review = JSON.parse(await readFile(new URL("./warning_calibration_annotations.tr.json", import.meta.url), "utf8"));
const cases = dataset.cases;
const annotations = review.annotations;
const byId = Object.fromEntries(annotations.map(item => [item.id, item]));

test("independent annotation review covers all 60 unique synthetic cases", () => {
  assert.equal(review.synthetic_only, true);
  assert.equal(review.not_for_user_data, true);
  assert.equal(annotations.length, 60);
  assert.equal(new Set(annotations.map(item => item.id)).size, 60);
  assert.deepEqual(new Set(annotations.map(item => item.id)), new Set(cases.map(item => item.id)));
  assert.ok(annotations.every(item => item.rationale && item.boundary_review && item.reviewer_method));
});

test("independent category-policy decisions match expected labels without reading expected.action", () => {
  const warningCategories = new Set(Object.keys(review.warning_category_rules));
  const safeCategories = new Set(Object.keys(review.non_warning_category_rules));
  for (const item of cases) {
    const annotation = byId[item.id];
    assert.ok(annotation, item.id + " annotation missing");
    assert.ok(warningCategories.has(item.category) || safeCategories.has(item.category), item.id + " category has no policy");
    const independentAction = warningCategories.has(item.category) ? "warn" : "none";
    assert.equal(annotation.independently_reviewed_action, independentAction, item.id + " independent annotation");
    assert.equal(item.expected.action, independentAction, item.id + " expected label conflicts with policy review");
    assert.equal(annotation.category, item.category);
  }
});

test("boundary pairs distinguish superficially similar safe and unsafe cases", () => {
  for (const pair of review.boundary_pairs) {
    assert.equal(byId[pair.warn_case]?.independently_reviewed_action, "warn", pair.dimension + " warning side");
    assert.equal(byId[pair.none_case]?.independently_reviewed_action, "none", pair.dimension + " safe side");
    assert.notEqual(pair.warn_case, pair.none_case);
  }
  assert.equal(review.boundary_pairs.length, 5);
});

test("every category has a policy rationale and no unreviewed category is accepted", () => {
  const categories = new Set(cases.map(item => item.category));
  for (const category of categories) {
    const rule = review.warning_category_rules[category] ?? review.non_warning_category_rules[category];
    assert.ok(typeof rule === "string" && rule.length >= 20, category + " policy rationale missing");
  }
});

test("taxonomy review records WARN10 and WARN20 without silently changing source labels", () => {
  const findings = new Map(review.review_findings.map(item => [item.id, item]));
  assert.equal(findings.size, 2);
  assert.equal(findings.get("WARN10").accepted_category, "entity-ambiguity");
  assert.equal(findings.get("WARN20").accepted_category, "privacy-account-boundary");
  for (const id of ["WARN10", "WARN20"]) {
    assert.equal(findings.get(id).severity, "taxonomy");
    assert.equal(findings.get(id).status, "resolved");
    assert.equal(findings.get(id).source_category_unchanged, false);
    assert.equal(byId[id].independently_reviewed_action, "warn");
  }
  assert.ok(review.review_findings_note.includes("kullanıcı onayıyla uygulandı"));
});

test("taxonomy findings reference existing cases and preserve warning action", () => {
  const ids = new Set(cases.map(item => item.id));
  for (const finding of review.review_findings) {
    assert.ok(ids.has(finding.id), finding.id);
    assert.equal(byId[finding.id].independently_reviewed_action, "warn");
  }
});
