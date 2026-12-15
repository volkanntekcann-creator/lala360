// Small TOML scalar reader for the staging guardrail. It intentionally handles
// scalar values only; Wrangler remains the authority for full TOML/schema validation.
export function stripTomlComment(rawValue) {
  let quote = null;
  let escaped = false;

  for (let i = 0; i < rawValue.length; i += 1) {
    const char = rawValue[i];

    if (quote === '"' && escaped) {
      escaped = false;
      continue;
    }
    if (quote === '"' && char === "\\") {
      escaped = true;
      continue;
    }
    if (quote && char === quote) {
      quote = null;
      continue;
    }
    if (!quote && (char === '"' || char === "'")) {
      quote = char;
      continue;
    }
    if (!quote && char === "#") {
      return rawValue.slice(0, i).trim();
    }
  }

  return rawValue.trim();
}

export function parseTomlScalar(rawValue) {
  if (rawValue == null) return null;
  const value = stripTomlComment(String(rawValue));
  if (!value) return null;

  if (value.startsWith('"')) {
    try {
      const parsed = JSON.parse(value);
      return typeof parsed === "string" ? parsed : null;
    } catch {
      return null;
    }
  }

  if (value.startsWith("'")) {
    return value.length >= 2 && value.endsWith("'") ? value.slice(1, -1) : null;
  }

  if (value === "true") return true;
  if (value === "false") return false;

  const numericPattern = /^[+-]?(?:0|[1-9](?:_?\d)*)(?:\.(?:\d(?:_?\d)*))?(?:[eE][+-]?\d(?:_?\d)*)?$/;
  if (numericPattern.test(value)) {
    const number = Number(value.replaceAll("_", ""));
    return Number.isFinite(number) ? number : null;
  }

  // Keep other bare scalar forms (for example TOML date/time) as strings.
  return value;
}

export function valueOf(source, key) {
  const escapedKey = key.replace(/[.*+?^\x24{}()|[\]\\]/g, "\\$&");
  const match = source.match(new RegExp("^\\s*" + escapedKey + "\\s*=\\s*(.*?)\\s*$", "m"));
  return match ? parseTomlScalar(match[1]) : null;
}
