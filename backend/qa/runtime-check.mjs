import assert from "node:assert/strict";
import { createLocalRuntime } from "../local-runtime.mjs";

// Run only local bindings. No remote Cloudflare resources or secrets are used.
const mf = createLocalRuntime({ projectId: "demo-dxr-staging" });
try {
  const health = await mf.dispatchFetch("http://localhost/health");
  assert.equal(health.status, 200);
  assert.deepEqual(await health.json(), { status: "ok" });
  const denied = await mf.dispatchFetch("http://localhost/api/chat", {
    method: "POST", headers: { Origin: "https://untrusted.example" }, body: "{}"
  });
  assert.equal(denied.status, 403);
  const unauthenticated = await mf.dispatchFetch("http://localhost/api/chat", {
    method: "POST", headers: { Origin: "http://localhost:8080" }, body: "{}"
  });
  assert.equal(unauthenticated.status, 401);
  assert.equal(unauthenticated.headers.get("access-control-allow-origin"), "http://localhost:8080");
  console.log("Local workerd health, CORS and authentication rejection checks passed.");
} finally {
  await mf.dispose();
}
