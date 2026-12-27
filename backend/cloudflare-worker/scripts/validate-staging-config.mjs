import { readFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import path from "node:path";
import { valueOf } from "./toml-scalar.mjs";

const workerRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const deployMode = process.argv.includes("--for-deploy");

function sectionValue(source, section, key) {
  const start = source.indexOf(section);
  if (start < 0) return null;
  const bodyStart = start + section.length;
  const remaining = source.slice(bodyStart);
  const nextHeader = remaining.search(/\r?\n\s*\[/);
  const body = nextHeader < 0 ? remaining : remaining.slice(0, nextHeader);
  return valueOf(body, key);
}

function requireValue(actual, expected, label) {
  if (actual !== expected) {
    throw new Error(label + ": expected " + JSON.stringify(expected) + ", got " + JSON.stringify(actual));
  }
}

const apiPath = path.join(workerRoot, "wrangler.staging.toml");
const productionApiPath = path.join(workerRoot, "wrangler.toml");
const [api, productionApi] = await Promise.all([
  readFile(apiPath, "utf8"),
  readFile(productionApiPath, "utf8")
]);

async function assertEntrypointExists(config, label) {
  const entrypoint = valueOf(config, "main");
  if (typeof entrypoint !== "string" || !entrypoint.trim()) {
    throw new Error(label + " must declare a main entrypoint.");
  }
  const resolved = path.resolve(workerRoot, entrypoint);
  if (!resolved.startsWith(workerRoot + path.sep)) {
    throw new Error(label + " entrypoint must stay inside the Worker directory.");
  }
  await readFile(resolved, "utf8");
}

await Promise.all([
  assertEntrypointExists(api, "Staging API Worker"),
  assertEntrypointExists(productionApi, "Production API Worker")
]);

requireValue(valueOf(productionApi, "name"), "lala360", "Existing API Worker name");
requireValue(valueOf(api, "name"), "lala360-staging", "API staging Worker name");
requireValue(valueOf(api, "main"), "src/index.js", "API staging entrypoint");
requireValue(sectionValue(api, "[[d1_databases]]", "binding"), "DB", "API staging D1 binding");
requireValue(sectionValue(api, "[[d1_databases]]", "database_name"), "lala360-memory-staging", "Staging D1 database name");
requireValue(sectionValue(api, "[[d1_databases]]", "migrations_dir"), "migrations", "Staging D1 migrations directory");
requireValue(sectionValue(api, "[[vectorize]]", "binding"), "MEMORY_INDEX", "Staging Vectorize binding");
requireValue(sectionValue(api, "[[vectorize]]", "index_name"), "lala360-memory-staging", "Staging Vectorize index name");
if (productionApi.includes("[[vectorize]]") || valueOf(productionApi, "MEMORY_INDEX")) {
  throw new Error("Production API config must not inherit the staging-only memory Vectorize binding.");
}

// The Google sign-in challenge endpoint intentionally fails closed without this
// binding. Keep the static preflight aligned with auth_api.js and the deployed config.
requireValue(sectionValue(api, "[[ratelimits]]", "name"), "AUTH_CHALLENGE_LIMITER", "Google auth challenge rate-limit binding");
requireValue(sectionValue(api, "[[ratelimits]]", "namespace_id"), "360012027", "Staging auth challenge rate-limit namespace");
requireValue(sectionValue(api, "[ratelimits.simple]", "limit"), 10, "Staging auth challenge rate limit");
requireValue(sectionValue(api, "[ratelimits.simple]", "period"), 60, "Staging auth challenge rate-limit period");
requireValue(valueOf(api, "LALA_SESSION_ISSUER"), "lala360", "Staging session issuer");
requireValue(valueOf(api, "LALA_SESSION_AUDIENCE"), "lala360-api", "Staging session audience");

const googleWebClientId = valueOf(api, "GOOGLE_WEB_CLIENT_ID");
const googleClientPlaceholder = "REPLACE_WITH_GOOGLE_WEB_CLIENT_ID";
const googleClientPattern = /^[0-9]+-[A-Za-z0-9_-]+\.apps\.googleusercontent\.com$/;
if (googleWebClientId !== googleClientPlaceholder && !googleClientPattern.test(googleWebClientId || "")) {
  throw new Error("GOOGLE_WEB_CLIENT_ID must be the explicit placeholder or a valid Google OAuth Web Client ID.");
}
if (deployMode && googleWebClientId === googleClientPlaceholder) {
  throw new Error("Refusing staging deploy: configure GOOGLE_WEB_CLIENT_ID from Google Cloud Console first.");
}

const databaseId = sectionValue(api, "[[d1_databases]]", "database_id");
const placeholder = "REPLACE_WITH_STAGING_D1_DATABASE_ID";
if (deployMode) {
  if (!databaseId || databaseId === placeholder || !/^(?:[a-f0-9]{32}|[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12})$/i.test(databaseId)) {
    throw new Error("Refusing staging deploy: set the real Cloudflare D1 database_id in wrangler.staging.toml first.");
  }
} else if (databaseId !== placeholder && !/^(?:[a-f0-9]{32}|[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12})$/i.test(databaseId || "")) {
  throw new Error("Staging D1 database_id must be the explicit placeholder or a 32-character hexadecimal or UUID Cloudflare ID.");
}

console.log(deployMode
  ? "Staging API Worker deployment configuration validated."
  : "Staging configuration structure validated. D1 placeholder is permitted only for static CI checks.");
