import { bindings, defineConfig } from "cf/config";

// Empty settings keep an unconfigured build unable to authenticate users.
const project = process.env.DXR_STAGING_FIREBASE_PROJECT_ID || "";
const origins = process.env.DXR_STAGING_ALLOWED_ORIGINS || "";
const namespace = process.env.DXR_STAGING_RATE_LIMIT_NAMESPACE || "";
if (project === "dark-x-ai-666" || (project && !/^[a-z][a-z0-9-]{4,28}[a-z0-9]$/.test(project))) {
  throw new Error("Use a separate, valid staging Firebase project ID.");
}
if (project && (!origins || !/^\d+$/.test(namespace))) {
  throw new Error("Staging requires explicit origins and a unique rate-limit namespace.");
}
for (const origin of origins.split(",").map(s => s.trim()).filter(Boolean)) {
  const url = new URL(origin);
  if (url.origin !== origin || (url.protocol !== "https:" &&
      !/^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(origin)) ||
      url.hostname === "dark-x-ai.pages.dev") {
    throw new Error("Use exact staging HTTPS origins or local loopback origins.");
  }
}

// The Worker name is fixed to prevent accidental production deployment.
export default defineConfig({
  worker: {
    name: "dxr-gateway-staging",
    compatibilityDate: "2026-12-30",
    entrypoint: "./src/index.js",
    env: {
      FIREBASE_PROJECT_ID: bindings.text(project),
      ALLOWED_ORIGINS: bindings.text(origins),
      ALLOW_PAID: bindings.text("false"),
      OPENROUTER_API_KEY: bindings.secret(),
      ...(process.env.DXR_ENABLE_SEARCH === "true" ? { BRAVE_SEARCH_API_KEY: bindings.secret() } : {}),
      ...(process.env.DXR_ENABLE_CUSTOM_PROVIDER === "true" ? {
        CUSTOM_PROVIDER_API_KEY: bindings.secret(),
        CUSTOM_PROVIDER_BASE_URL: bindings.text(process.env.CUSTOM_PROVIDER_BASE_URL || ""),
        CUSTOM_PROVIDER_NAME: bindings.text(process.env.CUSTOM_PROVIDER_NAME || "Custom"),
        CUSTOM_MODEL_CATALOG: bindings.text(process.env.CUSTOM_MODEL_CATALOG || "[]")
      } : {}),
      ...(namespace ? { USER_RATE_LIMIT: bindings.rateLimit({
        namespace,
        simple: { limit: 20, period: 60 }
      }) } : {})
    }
  }
});
