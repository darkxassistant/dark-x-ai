import test from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const cwd = fileURLToPath(new URL("../", import.meta.url));
function check(settings) {
  const env = { ...process.env };
  for (const key of ["DXR_STAGING_FIREBASE_PROJECT_ID", "DXR_STAGING_ALLOWED_ORIGINS",
    "DXR_STAGING_RATE_LIMIT_NAMESPACE"]) delete env[key];
  return spawnSync(process.execPath, ["--input-type=module", "-e",
    "import('./cloudflare.config.ts')"], { cwd, env: { ...env, ...settings }, encoding: "utf8" });
}
test("staging config rejects production and incomplete settings", () => {
  assert.notEqual(check({ DXR_STAGING_FIREBASE_PROJECT_ID: "dark-x-ai-666" }).status, 0);
  assert.notEqual(check({ DXR_STAGING_FIREBASE_PROJECT_ID: "demo-dxr-staging" }).status, 0);
  assert.notEqual(check({
    DXR_STAGING_FIREBASE_PROJECT_ID: "demo-dxr-staging",
    DXR_STAGING_ALLOWED_ORIGINS: "https://dark-x-ai.pages.dev",
    DXR_STAGING_RATE_LIMIT_NAMESPACE: "938472"
  }).status, 0);
});
test("unconfigured and isolated staging configurations load", () => {
  assert.equal(check({}).status, 0);
  const result = check({
    DXR_STAGING_FIREBASE_PROJECT_ID: "demo-dxr-staging",
    DXR_STAGING_ALLOWED_ORIGINS: "http://localhost:8080",
    DXR_STAGING_RATE_LIMIT_NAMESPACE: "938472"
  });
  assert.equal(result.status, 0, result.stderr);
});
