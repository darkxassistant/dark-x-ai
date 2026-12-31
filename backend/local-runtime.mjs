import { fileURLToPath } from "node:url";
import { Miniflare, convertV4MiniflareOptions } from "miniflare";

// Explicit local bindings keep this runner independent of remote Cloudflare resources.
export function createLocalRuntime({ projectId = "", origins = "http://localhost:8080", secrets = {}, port = 0 } = {}) {
  if (projectId === "dark-x-ai-666") throw new Error("Use a separate staging Firebase project.");
  return new Miniflare(convertV4MiniflareOptions({
    workers: [{
      name: "dxr-local",
      modules: ["index.js", "auth.js", "models.js", "providers.js"].map(name => ({
        type: "ESModule", path: fileURLToPath(new URL("./src/" + name, import.meta.url))
      })),
      compatibilityDate: "2026-12-30",
      bindings: {
        FIREBASE_PROJECT_ID: projectId,
        ALLOWED_ORIGINS: origins,
        ALLOW_PAID: "false",
        ...(secrets.OPENROUTER_API_KEY ? { OPENROUTER_API_KEY: secrets.OPENROUTER_API_KEY } : {}),
        ...(secrets.BRAVE_SEARCH_API_KEY ? { BRAVE_SEARCH_API_KEY: secrets.BRAVE_SEARCH_API_KEY } : {})
      },
      ratelimits: { USER_RATE_LIMIT: { namespace_id: "938471", simple: { limit: 20, period: 60 } } },
      unsafeRegisterWorker: false
    }],
    host: "127.0.0.1",
    port
  }));
}
