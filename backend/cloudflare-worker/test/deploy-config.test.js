import test from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import path from "node:path";

const workerRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const validator = path.join(workerRoot, "scripts", "validate-staging-config.mjs");

test("staging config structure is valid while the D1 ID remains an explicit placeholder", () => {
  const result = spawnSync(process.execPath, [validator], { encoding: "utf8" });
  assert.equal(result.status, 0, result.stderr || result.stdout);
  assert.match(result.stdout, /structure validated/);
});

test("staging deploy validation fails closed until a real D1 database ID is configured", () => {
  const result = spawnSync(process.execPath, [validator, "--for-deploy"], { encoding: "utf8" });
  assert.notEqual(result.status, 0);
  assert.match(result.stderr, /Refusing staging deploy/);
});
