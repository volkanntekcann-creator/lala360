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

function isValidD1DatabaseId(value) {
  return /^(?:[a-f0-9]{32}|[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})$/i.test(value || "");
}

const apiPath = path.join(workerRoot, "wrangler.staging.toml");
const productionApiPath = path.join(workerRoot, "wrangler.toml");
const issuerPath = path.join(workerRoot, "token-issuer", "wrangler.staging.toml");
const issuerDefaultPath = path.join(workerRoot, "token-issuer", "wrangler.toml");
const [api, productionApi, issuer] = await Promise.all([
  readFile(apiPath, "utf8"),
  readFile(productionApiPath, "utf8"),
  readFile(issuerPath, "utf8")
]);

requireValue(valueOf(productionApi, "name"), "lala360", "Existing API Worker name");
requireValue(valueOf(api, "name"), "lala360-staging", "API staging Worker name");
requireValue(valueOf(api, "main"), "src/index.js", "API staging entrypoint");
requireValue(sectionValue(api, "[[d1_databases]]", "binding"), "DB", "API staging D1 binding");
requireValue(sectionValue(api, "[[d1_databases]]", "database_name"), "lala360-memory-staging", "Staging D1 database name");
requireValue(sectionValue(api, "[[d1_databases]]", "migrations_dir"), "migrations", "Staging D1 migrations directory");

const databaseId = sectionValue(api, "[[d1_databases]]", "database_id");
const placeholder = "REPLACE_WITH_STAGING_D1_DATABASE_ID";
if (deployMode) {
  if (!databaseId || databaseId === placeholder || !isValidD1DatabaseId(databaseId)) {
    throw new Error("Refusing staging deploy: set a valid Cloudflare D1 database_id (UUID or 32-character hexadecimal ID) in wrangler.staging.toml first.");
  }
} else if (databaseId !== placeholder && !isValidD1DatabaseId(databaseId)) {
  throw new Error("Staging D1 database_id must be the explicit placeholder or a valid Cloudflare D1 UUID / 32-character hexadecimal ID.");
}

requireValue(valueOf(issuer, "name"), "lala360-staging-token-issuer", "Token issuer staging Worker name");
requireValue(valueOf(issuer, "main"), "src/index.js", "Token issuer entrypoint");
try {
  await readFile(issuerDefaultPath, "utf8");
  throw new Error("Token issuer must not have a default wrangler.toml; use its explicit staging config.");
} catch (error) {
  if (error.code !== "ENOENT") throw error;
}
if (issuer.includes("[[d1_databases]]")) {
  throw new Error("Token issuer must not bind the API Worker's D1 database.");
}
requireValue(sectionValue(issuer, "[[ratelimits]]", "name"), "RATE_LIMITER", "Token issuer rate-limit binding name");
requireValue(sectionValue(issuer, "[[ratelimits]]", "namespace_id"), "360012026", "Token issuer rate-limit namespace");
requireValue(sectionValue(issuer, "[ratelimits.simple]", "limit"), 10, "Token issuer rate-limit request limit");
requireValue(sectionValue(issuer, "[ratelimits.simple]", "period"), 60, "Token issuer rate-limit period");

console.log(deployMode
  ? "Staging deployment configuration validated (API + token issuer)."
  : "Staging configuration structure and D1 database ID format validated.");
