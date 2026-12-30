import { existsSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { createLocalRuntime } from "./local-runtime.mjs";

const vars = fileURLToPath(new URL("./.dev.vars", import.meta.url));
if (existsSync(vars)) process.loadEnvFile(vars);
const runtime = createLocalRuntime({
  projectId: process.env.DXR_STAGING_FIREBASE_PROJECT_ID || "",
  origins: process.env.DXR_STAGING_ALLOWED_ORIGINS || "http://localhost:8080,http://127.0.0.1:8080",
  secrets: process.env,
  port: 8787
});
console.log("Local gateway listening at " + await runtime.ready);
for (const signal of ["SIGINT", "SIGTERM"]) {
  process.once(signal, async () => { await runtime.dispose(); process.exit(0); });
}
