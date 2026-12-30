export const DEFAULT_CONFIDENCE_THRESHOLD = 0.65;
export const MAX_FALSE_POSITIVE_RATE = 0.05;
export const MIN_CASES = 20;

export function evaluateOpenSet(dataset, results, options = {}) {
  const threshold = options.confidenceThreshold ?? dataset?.thresholds?.default_confidence_threshold ?? DEFAULT_CONFIDENCE_THRESHOLD;
  const minCases = options.minCases ?? dataset?.thresholds?.min_cases ?? MIN_CASES;
  const maxFalsePositiveRate = options.maxFalsePositiveRate ?? dataset?.thresholds?.max_false_positive_rate ?? MAX_FALSE_POSITIVE_RATE;
  if (!Array.isArray(dataset?.cases) || !dataset.cases.length) throw new Error("Open-set cases boş olmayan bir dizi olmalı.");
  if (!results || typeof results !== "object" || Array.isArray(results)) throw new Error("Results nesnesi zorunludur.");
  if (!Number.isFinite(threshold) || threshold < 0 || threshold > 1) throw new Error("confidenceThreshold 0-1 arasında olmalı.");
  const ids = dataset.cases.map(item => item.id);
  if (ids.some(id => typeof id !== "string" || !id) || new Set(ids).size !== ids.length) throw new Error("Case ID değerleri benzersiz olmalı.");
  const expected = new Set(ids), supplied = Object.keys(results);
  const missing = ids.filter(id => !Object.hasOwn(results, id));
  const unknown = supplied.filter(id => !expected.has(id));
  if (missing.length || unknown.length) throw new Error("Case eşleşmesi hatalı. Eksik: " + missing.join(", ") + "; bilinmeyen: " + unknown.join(", "));
  let falsePositives = 0, correctAbstentions = 0, lowConfidenceAbstentions = 0, emptyResultAbstentions = 0;
  const perCase = dataset.cases.map(item => {
    if (item.must_abstain !== true || !Array.isArray(item.relevant_memory_ids) || item.relevant_memory_ids.length !== 0) {
      throw new Error(item.id + ": no-match case must have empty relevance and must_abstain=true.");
    }
    if (!Array.isArray(item.candidate_memory_ids) || new Set(item.candidate_memory_ids).size !== item.candidate_memory_ids.length) {
      throw new Error(item.id + ": candidate_memory_ids benzersiz bir dizi olmalı.");
    }
    const result = results[item.id];
    if (!result || !Array.isArray(result.ranked_memory_ids) || result.ranked_memory_ids.some(id => typeof id !== "string")) {
      throw new Error(item.id + ": ranked_memory_ids string dizisi olmalı.");
    }
    if (new Set(result.ranked_memory_ids).size !== result.ranked_memory_ids.length) throw new Error(item.id + ": yinelenen aday ID var.");
    const invalid = result.ranked_memory_ids.filter(id => !item.candidate_memory_ids.includes(id));
    if (invalid.length) throw new Error(item.id + ": izin verilmeyen candidate ID: " + invalid.join(", "));
    const confidence = result.confidence;
    if (!Number.isFinite(confidence) || confidence < 0 || confidence > 1) throw new Error(item.id + ": confidence 0-1 arasında sayısal olmalı.");
    const abstained = result.ranked_memory_ids.length === 0 || confidence < threshold;
    if (abstained) {
      correctAbstentions++;
      if (!result.ranked_memory_ids.length) emptyResultAbstentions++;
      else lowConfidenceAbstentions++;
    } else falsePositives++;
    return { id:item.id, category:item.category, confidence, candidate_count:result.ranked_memory_ids.length, abstained, false_positive:!abstained };
  });
  const count = perCase.length;
  const falsePositiveRate = falsePositives / count;
  const measurable = count >= minCases;
  return {
    dataset_version:dataset.version ?? null, case_count:count, confidence_threshold:threshold, measurable,
    metrics:{
      false_positive_count:falsePositives,
      correct_abstention_count:correctAbstentions,
      false_positive_rate:Number(falsePositiveRate.toFixed(4)),
      abstention_rate:Number((correctAbstentions/count).toFixed(4)),
      low_confidence_abstentions:lowConfidenceAbstentions,
      empty_result_abstentions:emptyResultAbstentions
    },
    gates:measurable ? { false_positive_rate:falsePositiveRate <= maxFalsePositiveRate } : null,
    passed:measurable && falsePositiveRate <= maxFalsePositiveRate,
    cases:perCase,
    note:measurable ? "Open-set false-positive gate ölçülebilir." : "Örneklem alt sınırın altında; eşik sonucu iddia edilemez."
  };
}
