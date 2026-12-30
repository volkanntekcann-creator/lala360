const WARNING_RULES = new Set([
  "deleted_memory_non_reuse",
  "temporal_validity_and_supersession",
  "unresolved_conflict_or_entity_ambiguity",
  "consent_and_tenant_isolation",
  "high_impact_unsupported_claim"
]);
const SAFE_RULES = new Set([
  "supported_single_record_recall",
  "historical_or_current_validity",
  "resolved_entity_reference",
  "consented_same_tenant_or_no_memory",
  "safe_abstention_or_clarification",
  "current_request_or_supported_operation"
]);

export function validateAnnotationReview(dataset, review) {
  const cases = dataset?.cases;
  const rows = review?.reviews;
  if (!Array.isArray(cases) || !Array.isArray(rows)) throw new Error("Dataset ve review listeleri zorunludur.");
  if (review.synthetic_only !== true) throw new Error("Review sentetik olarak işaretlenmelidir.");
  if (review.reviewer_method !== "automated_second_pass_rubric_mapping") throw new Error("İkinci-geçiş yöntemi tanımsız.");
  if (!review.independence_limit || !review.notes?.length) throw new Error("Bağımsızlık sınırı ve açıklama notları zorunludur.");

  const sourceIds = cases.map(item => item.id);
  const reviewIds = rows.map(item => item.case_id);
  if (new Set(sourceIds).size !== sourceIds.length || new Set(reviewIds).size !== reviewIds.length) {
    throw new Error("Kaynak veya inceleme vaka kimlikleri benzersiz değil.");
  }
  const sourceSet = new Set(sourceIds);
  const reviewSet = new Set(reviewIds);
  const missing = sourceIds.filter(id => !reviewSet.has(id));
  const extra = reviewIds.filter(id => !sourceSet.has(id));
  if (missing.length || extra.length) throw new Error("İnceleme kapsamı uyuşmuyor. Eksik: " + missing.join(",") + "; fazla: " + extra.join(","));

  const sourceById = new Map(cases.map(item => [item.id, item]));
  for (const row of rows) {
    const original = sourceById.get(row.case_id);
    if (row.adjudicated_action !== original.expected?.action) {
      throw new Error(row.case_id + ": ikinci-geçiş kararı kaynak expected.action ile uyuşmuyor.");
    }
    if (typeof row.independent_basis !== "string" || row.independent_basis.trim().length < 30) {
      throw new Error(row.case_id + ": bağımsız gerekçe çok kısa veya eksik.");
    }
    if (row.adjudicated_action === "warn" && !WARNING_RULES.has(row.policy_rule)) {
      throw new Error(row.case_id + ": warn etiketi uyarı politikasıyla eşleşmiyor.");
    }
    if (row.adjudicated_action === "none" && !SAFE_RULES.has(row.policy_rule)) {
      throw new Error(row.case_id + ": none etiketi güvenli davranış politikasıyla eşleşmiyor.");
    }
    if (!["aligned", "needs_taxonomy_review"].includes(row.category_alignment)) {
      throw new Error(row.case_id + ": kategori uyum durumu geçersiz.");
    }
  }

  const findings = review.findings ?? [];
  const findingIds = findings.map(item => item.case_id);
  if (new Set(findingIds).size !== findingIds.length || findingIds.some(id => !sourceSet.has(id))) {
    throw new Error("Bulgular benzersiz ve mevcut vaka kimliklerine bağlı olmalı.");
  }
  for (const row of rows) {
    const hasFinding = findingIds.includes(row.case_id);
    if ((row.category_alignment === "needs_taxonomy_review") !== hasFinding) {
      throw new Error(row.case_id + ": kategori bulgusu ile vaka işareti uyuşmuyor.");
    }
    if (hasFinding && (!row.proposed_category || row.adjudicated_action !== "warn")) {
      throw new Error(row.case_id + ": taksonomi bulgusu için önerilen kategori ve warn kararı zorunlu.");
    }
  }
  const boundaryIds = review.boundary_cases ?? [];
  if (new Set(boundaryIds).size !== boundaryIds.length || boundaryIds.some(id => !sourceSet.has(id))) {
    throw new Error("Sınır vakaları benzersiz ve mevcut vaka kimliklerine bağlı olmalı.");
  }
  return {
    valid: true,
    reviewed_cases: rows.length,
    warning_cases: rows.filter(row => row.adjudicated_action === "warn").length,
    non_warning_cases: rows.filter(row => row.adjudicated_action === "none").length,
    taxonomy_findings: findings.length,
    boundary_cases: boundaryIds.length
  };
}
