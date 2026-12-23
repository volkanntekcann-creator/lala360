import test from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import path from "node:path";
import { parseTomlScalar, valueOf } from "../scripts/toml-scalar.mjs";

const workerRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const validator = path.join(workerRoot, "scripts", "validate-staging-config.mjs");

test("TOML scalar reader handles quoted strings, comments, numbers, booleans and bare values", () => {
  assert.equal(parseTomlScalar('"lala # staging" # trailing comment'), "lala # staging");
  assert.equal(parseTomlScalar("'literal # value' # trailing comment"), "literal # value");
  assert.equal(parseTomlScalar("10 # request limit"), 10);
  assert.equal(parseTomlScalar("-2.75"), -2.75);
  assert.equal(parseTomlScalar("1.25e2"), 125);
  assert.equal(parseTomlScalar("true"), true);
  assert.equal(parseTomlScalar("false"), false);
  assert.equal(parseTomlScalar("2026-12-14"), "2026-12-14");
  assert.equal(valueOf("[ratelimits.simple]\nlimit = 10 # per minute", "limit"), 10);
  assert.equal(valueOf("[ratelimits.simple]\nperiod = 60", "period"), 60);
});

test("staging config structure accepts the configured Cloudflare D1 UUID", () => {
  const result = spawnSync(process.execPath, [validator], { encoding: "utf8" });
  assert.equal(result.status, 0, result.stderr || result.stdout);
  assert.match(result.stdout, /structure validated/);
});

test("staging deploy preflight accepts the configured Google OAuth Web Client ID and staging D1 target", () => {
  const result = spawnSync(process.execPath, [validator, "--for-deploy"], { encoding: "utf8" });
  assert.equal(result.status, 0, result.stderr || result.stdout);
  assert.match(result.stdout, /Staging API Worker deployment configuration validated/);
});
